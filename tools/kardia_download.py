#!/usr/bin/env python3
"""Download your own ECG recordings from the Kardia (AliveCor) cloud as .atc files.

The Kardia Android app syncs every recording to AliveCor's servers and stores,
per recording, a raw and a filtered ("enhanced") .atc file. The app never exposes
these, but the same REST API it uses is reachable with your account credentials.

Login flow (reverse-engineered from com.alivecor.aliveecg v5.61.0). The Kardia API
endpoints hang off a base URL of https://{host}/i/v1/ :
  1. Firebase sign-in: POST to Google Identity Toolkit with the app's web API key,
       https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=<KEY>
       body {email, password, returnSecureToken:true} -> Firebase idToken
  2. Exchange for a Kardia session:
       GET {base}authenticate/{idToken}  -> JSON { "auth_token": ..., "public_id": ... }
  3. GET {base}sync   header: Authorization: <auth_token>
                      -> JSON { "recordings": [ ... ], "next_page": ... }
  4. Each recording carries atcFileOriginalURL / atcFileEnhancedURL (download those),
     or inline base64 in atcFileOriginal / atcFileEnhanced.

The web API key and host are baked into the APK and set as defaults below. One detail
could not be fully pinned down and is configurable with diagnostics: the exact /sync
query + pagination (the script follows next_page / X-Next-Page). Use --dump-first to
inspect the raw sync JSON.

Standard library only (urllib). No pip install needed.

Examples:
  python3 tools/kardia_download.py --email you@example.com --out recordings/ --csv
  python3 tools/kardia_download.py --email you@example.com --region eu
  python3 tools/kardia_download.py --email you@example.com -v --dump-first
"""
import argparse
import base64
import getpass
import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request

try:
    import atc  # tools/atc.py, for optional CSV conversion
except ImportError:
    atc = None

HOSTS = {
    "us": "us-kardia-production.alivecor.com",
    "eu": "eu-kardia-production.alivecor.com",
    "global": "global-kardia-production.alivecor.com",
}

# The app's Retrofit base URL is https://{host}/i/v1/ ; all endpoints are relative to it.
DEFAULT_BASE_PATH = "i/v1"

# Firebase web API key + project baked into the APK's resources (google_api_key,
# project_id = "aliveecg-android"). Used only for the email/password sign-in step.
FIREBASE_API_KEY = "AIzaSyBo5xFkcu0gh53x1gXgPSze37P_lGUKBDQ"
IDENTITY_TOOLKIT = "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword"

# App version string the real client sends; some endpoints reject unknown clients.
USER_AGENT = "com.alivecor.aliveecg/5.61.0 (OpenEKG downloader)"

# Keys seen in the app's models; we search tolerantly since JSON shapes vary by version.
TOKEN_KEYS = ("auth_token", "authtoken", "token", "access_token")
USERID_KEYS = ("userid", "userId", "public_id", "id")
URL_ORIGINAL_KEYS = ("atcFileOriginalURL", "atcOriginalUrl", "atc_url_original")
URL_ENHANCED_KEYS = ("atcFileEnhancedURL", "atcEnhancedUrl", "atc_url_enhanced")
INLINE_ORIGINAL_KEYS = ("atcFileOriginal", "atcOriginal")
INLINE_ENHANCED_KEYS = ("atcFileEnhanced", "atcEnhanced")
RECORDED_AT_KEYS = ("recordedAt", "recorded_at", "recordedAtUtc")
REC_ID_KEYS = ("deviceRecordingId", "public_id", "publicId", "id", "local_id")


def _first(d, keys, default=None):
    """First present, non-empty value among keys in dict d."""
    for k in keys:
        v = d.get(k)
        if v not in (None, ""):
            return v
    return default


def _request(url, data=None, headers=None, method=None, timeout=60):
    req = urllib.request.Request(url, data=data, method=method)
    req.add_header("User-Agent", USER_AGENT)
    req.add_header("Accept", "application/json, */*")
    for k, v in (headers or {}).items():
        req.add_header(k, v)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.status, r.headers, r.read()
    except urllib.error.HTTPError as e:
        return e.code, e.headers, e.read()


def firebase_signin(api_key, email, password, verbose=False):
    """Step 1: email/password -> Firebase ID token, via Google Identity Toolkit."""
    url = IDENTITY_TOOLKIT + "?key=" + urllib.parse.quote(api_key)
    body = json.dumps({
        "email": email, "password": password, "returnSecureToken": True,
    }).encode()
    status, _, raw = _request(
        url, data=body, headers={"Content-Type": "application/json"})
    text = raw.decode("utf-8", "replace")
    if verbose:
        print("  [firebase] HTTP %d, %d bytes" % (status, len(raw)), file=sys.stderr)
    try:
        obj = json.loads(text)
    except json.JSONDecodeError:
        raise SystemExit("Firebase sign-in response was not JSON:\n%s" % text[:1000])
    if status != 200:
        msg = obj.get("error", {}).get("message", text[:300])
        hint = {
            "EMAIL_NOT_FOUND": "no account with that email",
            "INVALID_PASSWORD": "wrong password",
            "INVALID_LOGIN_CREDENTIALS": "wrong email or password",
            "USER_DISABLED": "account disabled",
            "TOO_MANY_ATTEMPTS_TRY_LATER": "rate-limited by Google; wait and retry",
        }.get(msg, "")
        raise SystemExit("Firebase sign-in failed (HTTP %d): %s%s"
                         % (status, msg, "  (%s)" % hint if hint else ""))
    id_token = obj.get("idToken")
    if not id_token:
        raise SystemExit("Firebase sign-in OK but no idToken. Keys: %s"
                         % list(obj.keys()))
    return id_token, obj


def exchange_token(base, id_token, verbose=False):
    """Step 2: GET {base}authenticate/{idToken} -> Kardia auth_token + public_id."""
    url = base + "authenticate/" + urllib.parse.quote(id_token, safe="")
    status, _, raw = _request(url)
    text = raw.decode("utf-8", "replace")
    if verbose:
        print("  [exchange] HTTP %d, %d bytes" % (status, len(raw)), file=sys.stderr)
    if status != 200:
        raise SystemExit("Token exchange failed (HTTP %d):\n%s" % (status, text[:1000]))
    try:
        obj = json.loads(text)
    except json.JSONDecodeError:
        raise SystemExit("Exchange response was not JSON:\n%s" % text[:1000])
    token = _first(obj, TOKEN_KEYS)
    if not token:
        raise SystemExit(
            "Exchange OK but no auth_token in response. Keys: %s\nBody: %s"
            % (list(obj.keys()), text[:1000]))
    userid = _first(obj, USERID_KEYS)
    return token, userid, obj


def auth_header(token, scheme):
    if scheme == "raw":
        return token
    if scheme == "basic-token":
        # some AliveCor builds base64("token:") the token into Basic auth
        return "Basic " + base64.b64encode((token + ":").encode()).decode()
    return scheme.capitalize() + " " + token  # bearer / token


def fetch_sync_pages(base, host, sync_path, authz, verbose=False):
    """Yield parsed JSON pages, following next_page until exhausted."""
    url = base + sync_path.lstrip("/")
    seen = set()
    while url and url not in seen:
        seen.add(url)
        status, _, raw = _request(url, headers={"Authorization": authz})
        text = raw.decode("utf-8", "replace")
        if verbose:
            print("  [sync] GET %s -> HTTP %d, %d bytes" % (url, status, len(raw)),
                  file=sys.stderr)
        if status != 200:
            raise SystemExit("Sync failed (HTTP %d):\n%s" % (status, text[:1500]))
        try:
            page = json.loads(text)
        except json.JSONDecodeError:
            raise SystemExit("Sync response was not JSON:\n%s" % text[:1500])
        yield page
        nxt = page.get("next_page") or page.get("nextPage")
        if not nxt:
            break
        # next_page may be a full URL or a relative path/query
        if nxt.startswith("http"):
            url = nxt
        elif nxt.startswith("/"):
            url = "https://%s%s" % (host, nxt)  # absolute path from host root
        else:
            url = base + nxt  # relative to the API base (.../i/v1/)


def extract_recordings(page):
    """Return the list of recording objects from a sync page, tolerant of shape."""
    for key in ("recordings", "ekgs", "records"):
        v = page.get(key)
        if isinstance(v, list):
            return v
    return []


def safe_name(recorded_at, rec_id):
    base = (str(recorded_at or "unknown") + "_" + str(rec_id or "")).strip("_")
    return "".join(c if c.isalnum() or c in "-._" else "-" for c in base)


def download_atc(url, authz, verbose=False):
    status, _, raw = _request(url, headers={"Authorization": authz})
    if verbose:
        print("    GET %s -> HTTP %d, %d bytes" % (url, status, len(raw)), file=sys.stderr)
    if status != 200:
        return None
    return raw


def save_recording(rec, outdir, authz, want, make_csv, verbose=False):
    """Write the requested .atc variant(s) for one recording. Returns count saved."""
    recorded_at = _first(rec, RECORDED_AT_KEYS)
    rec_id = _first(rec, REC_ID_KEYS)
    name = safe_name(recorded_at, rec_id)
    variants = []
    if want in ("original", "both"):
        variants.append(("original", URL_ORIGINAL_KEYS, INLINE_ORIGINAL_KEYS))
    if want in ("enhanced", "both"):
        variants.append(("enhanced", URL_ENHANCED_KEYS, INLINE_ENHANCED_KEYS))

    saved = 0
    for label, url_keys, inline_keys in variants:
        data = None
        url = _first(rec, url_keys)
        if url:
            data = download_atc(url, authz, verbose)
        if data is None:
            inline = _first(rec, inline_keys)
            if inline:
                try:
                    data = base64.b64decode(inline)
                except (ValueError, TypeError):
                    data = None
        if data is None:
            continue
        if not data[:5] == b"ALIVE":
            print("    warning: %s %s does not start with ALIVE magic (got %r)"
                  % (name, label, data[:8]), file=sys.stderr)
        suffix = "" if want != "both" else "_" + label
        path = os.path.join(outdir, name + suffix + ".atc")
        with open(path, "wb") as f:
            f.write(data)
        saved += 1
        print("  saved %s (%d bytes)" % (path, len(data)))
        if make_csv and atc is not None and data[:5] == b"ALIVE":
            try:
                r = atc.parse(path)
                fmt = r["fmt"]
                mv = fmt["res_nV"] / 1e6
                csv_path = path[:-4] + ".csv"
                with open(csv_path, "w") as f:
                    f.write("time_s,ecg_mV\n")
                    for i, s in enumerate(r.get("ecg", ())):
                        f.write("%.5f,%.4f\n" % (i / fmt["fs_hz"], s * mv))
                print("    + %s (%d samples @ %d Hz)"
                      % (csv_path, len(r.get("ecg", ())), fmt["fs_hz"]))
            except Exception as e:  # noqa: BLE001 - best-effort conversion
                print("    csv conversion failed: %s" % e, file=sys.stderr)
    return saved


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__,
                                 formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--email", help="Kardia account email (for password login)")
    ap.add_argument("--password", help="account password (prompted if omitted)")
    ap.add_argument("--auth-token", help="use an existing Kardia auth_token and skip login "
                    "entirely (e.g. one captured from the running app)")
    ap.add_argument("--region", choices=HOSTS, default="us",
                    help="which AliveCor cloud (default: us)")
    ap.add_argument("--host", help="override host entirely, e.g. us-kardia-production.alivecor.com")
    ap.add_argument("--base-path", default=DEFAULT_BASE_PATH,
                    help="API path prefix under the host (default: i/v1)")
    ap.add_argument("--api-key", default=FIREBASE_API_KEY,
                    help="Firebase web API key for sign-in (default: the app's own)")
    ap.add_argument("--out", default="recordings", help="output directory")
    ap.add_argument("--which", choices=("original", "enhanced", "both"), default="both",
                    help="which .atc variant(s) to save (default: both)")
    ap.add_argument("--auth-scheme", default="raw",
                    choices=("raw", "bearer", "token", "basic-token"),
                    help="how to form the Authorization header (default: raw token)")
    ap.add_argument("--sync-path", default="sync", help="sync endpoint path (default: sync)")
    ap.add_argument("--csv", action="store_true",
                    help="also write a time_s,ecg_mV CSV next to each .atc")
    ap.add_argument("--dump-first", action="store_true",
                    help="print the first sync page's JSON and exit (for inspection)")
    ap.add_argument("-v", "--verbose", action="store_true")
    args = ap.parse_args(argv)

    host = args.host or HOSTS[args.region]
    base = "https://%s/%s/" % (host, args.base_path.strip("/")) if args.base_path.strip("/") \
        else "https://%s/" % host
    if args.auth_token:
        token, userid = args.auth_token, "(from --auth-token)"
        print("Using supplied auth token; skipping login.")
    else:
        if not args.email:
            raise SystemExit("Provide --email (password login) or --auth-token.")
        password = args.password or getpass.getpass("Kardia password for %s: " % args.email)
        print("Signing in to Firebase as %s ..." % args.email)
        id_token, _ = firebase_signin(args.api_key, args.email, password, args.verbose)
        print("  firebase ok; exchanging for Kardia session at %s ..." % base)
        token, userid, _ = exchange_token(base, id_token, args.verbose)
        print("  ok (user id: %s)" % userid)
    authz = auth_header(token, args.auth_scheme)

    os.makedirs(args.out, exist_ok=True)
    total_recs = 0
    total_saved = 0
    for page in fetch_sync_pages(base, host, args.sync_path, authz, args.verbose):
        if args.dump_first:
            print(json.dumps(page, indent=2)[:8000])
            return 0
        recs = extract_recordings(page)
        print("Page: %d recordings" % len(recs))
        for rec in recs:
            total_recs += 1
            total_saved += save_recording(
                rec, args.out, authz, args.which, args.csv, args.verbose)

    print("\nDone: %d recordings seen, %d .atc files written to %s/"
          % (total_recs, total_saved, args.out))
    if total_recs and not total_saved:
        print("No files saved. Run with --dump-first to inspect the recording JSON, "
              "then adjust the *_KEYS lists or --auth-scheme.", file=sys.stderr)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
