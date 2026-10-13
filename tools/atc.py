"""Parse AliveCor .atc ECG files (Kardia's native recording format).

Layout: b'ALIVE\\0\\0\\0', uint32 version, then chunks of
[4-byte tag][uint32 length][body][uint32 checksum]. Known tags:
  info  - timestamp, UUID, phone, app version, modulation ("19kHz 200Hz/mV")
  fmt   - uint8 format, uint16 sample rate (Hz), uint16 resolution (nV/LSB), uint16 flags
  ecg   - int16 little-endian samples
  pre   - pre-roll samples (v4+);  ann - annotations (beat marks)

Usage: python3 tools/atc.py file.atc [--csv out.csv]
"""
import struct, sys


def parse(path):
    d = open(path, 'rb').read()
    if d[:8] != b'ALIVE\0\0\0':
        raise ValueError('not an ATC file: %r' % d[:8])
    out = {'version': struct.unpack_from('<I', d, 8)[0], 'chunks': []}
    off = 12
    while off + 8 <= len(d):
        tag = d[off:off + 4].decode('latin1')
        n = struct.unpack_from('<I', d, off + 4)[0]
        body = d[off + 8:off + 8 + n]
        out['chunks'].append((tag, n))
        if tag == 'info':
            out['info'] = [s.decode('latin1') for s in body.split(b'\0') if s]
        elif tag == 'fmt ':
            out['fmt'] = dict(zip(('format', 'fs_hz', 'res_nV', 'flags'), struct.unpack_from('<BHHH', body)))
        elif tag == 'ecg ':
            out['ecg'] = struct.unpack_from('<%dh' % (n // 2), body)
        off += 8 + n + 4
    return out


def main(argv):
    r = parse(argv[1])
    fmt, ecg = r['fmt'], r.get('ecg', ())
    print('version', r['version'], 'chunks', r['chunks'])
    print('info', r.get('info'))
    print('fmt', fmt, 'samples', len(ecg), 'duration %.1fs' % (len(ecg) / fmt['fs_hz']))
    if '--csv' in argv:
        mv_per_lsb = fmt['res_nV'] / 1e6
        with open(argv[argv.index('--csv') + 1], 'w') as f:
            f.write('time_s,ecg_mV\n')
            for i, s in enumerate(ecg):
                f.write('%.5f,%.4f\n' % (i / fmt['fs_hz'], s * mv_per_lsb))


if __name__ == '__main__':
    main(sys.argv)
