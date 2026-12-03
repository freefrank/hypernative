"""Compile a text XML (manifest or res/ XML) to binary AXML with pyaxml.

Attribute values of the form "@type/name" or "@0x7f......" are turned into real
resource references (Res_value TYPE_REFERENCE); pyaxml alone would store them as strings.
Usage: mkxml.py in.xml out.bin [res.apk]
res.apk is an aapt-built APK whose resources.arsc resolves "@type/name".
"""
import re
import struct
import sys
import zipfile

import pyaxml
from lxml import etree

RES_STRING_POOL_TYPE = 0x0001
RES_XML_START_ELEMENT_TYPE = 0x0102
TYPE_REFERENCE = 0x01
TYPE_STRING = 0x03


RES_TABLE_PACKAGE_TYPE = 0x0200
RES_TABLE_TYPE_TYPE = 0x0201
NO_ENTRY = 0xFFFFFFFF


def load_ids(apk):
    """Map "@type/name" -> resource id by parsing resources.arsc of an aapt-built APK."""
    ids = {}
    if not apk:
        return ids
    with zipfile.ZipFile(apk) as z:
        arsc = z.read("resources.arsc")
    off = struct.unpack_from("<H", arsc, 2)[0]
    while off < len(arsc):
        ctype, hsize, csize = struct.unpack_from("<HHI", arsc, off)
        if ctype == RES_TABLE_PACKAGE_TYPE:
            (pkg_id,) = struct.unpack_from("<I", arsc, off + 8)
            type_off, _, key_off = struct.unpack_from("<III", arsc, off + 268)
            types = read_pool(arsc, off + type_off)
            keys = read_pool(arsc, off + key_off)
            sub = off + hsize
            while sub < off + csize:
                stype, shsize, ssize = struct.unpack_from("<HHI", arsc, sub)
                if stype == RES_TABLE_TYPE_TYPE:
                    type_id, flags = arsc[sub + 8], arsc[sub + 9]
                    count, entries_start = struct.unpack_from("<II", arsc, sub + 12)
                    if flags & 0x03:
                        sys.exit("sparse/offset16 resource tables are not supported")
                    offsets = struct.unpack_from("<%dI" % count, arsc, sub + shsize)
                    for index, eo in enumerate(offsets):
                        if eo == NO_ENTRY:
                            continue
                        (key,) = struct.unpack_from("<I", arsc, sub + entries_start + eo + 4)
                        ids["@%s/%s" % (types[type_id - 1], keys[key])] = (pkg_id << 24) | (type_id << 16) | index
                sub += ssize
        off += csize
    return ids


def read_pool(buf, off):
    _, header_size, _, count, _, flags, strings_start, _ = struct.unpack_from("<HHIIIIII", buf, off)
    utf8 = bool(flags & 0x100)
    offsets = struct.unpack_from("<%dI" % count, buf, off + header_size)
    base = off + strings_start
    out = []
    for o in offsets:
        p = base + o
        if utf8:
            p += 2 if buf[p] & 0x80 else 1           # utf16 length
            n = buf[p]
            if n & 0x80:
                n = ((n & 0x7F) << 8) | buf[p + 1]
                p += 2
            else:
                p += 1
            out.append(buf[p:p + n].decode("utf-8"))
        else:
            (n,) = struct.unpack_from("<H", buf, p)
            p += 2
            if n & 0x8000:
                (lo,) = struct.unpack_from("<H", buf, p)
                n = ((n & 0x7FFF) << 16) | lo
                p += 2
            out.append(buf[p:p + 2 * n].decode("utf-16-le"))
    return out


def patch_refs(data, ids):
    buf = bytearray(data)
    strings = None
    off = struct.unpack_from("<H", buf, 2)[0]  # skip RES_XML_TYPE header
    while off < len(buf):
        ctype, hsize, csize = struct.unpack_from("<HHI", buf, off)
        if ctype == RES_STRING_POOL_TYPE:
            strings = read_pool(buf, off)
        elif ctype == RES_XML_START_ELEMENT_TYPE:
            ext = off + hsize
            attr_start, attr_size, attr_count = struct.unpack_from("<HHH", buf, ext + 8)
            for i in range(attr_count):
                a = ext + attr_start + i * attr_size
                _, _, raw, _, _, dtype, value = struct.unpack_from("<IIIHBBI", buf, a)
                if dtype != TYPE_STRING or strings is None:
                    continue
                s = strings[value]
                if s.startswith("@0x"):
                    rid = int(s[1:], 16)
                elif s in ids:
                    rid = ids[s]
                elif re.match(r"^@\w+/\w+$", s):
                    sys.exit("unresolved resource reference: " + s)
                else:
                    continue
                struct.pack_into("<IHBBI", buf, a + 8, 0xFFFFFFFF, 8, 0, TYPE_REFERENCE, rid)
        off += csize
    return bytes(buf)


def main():
    src, dst = sys.argv[1], sys.argv[2]
    ids = load_ids(sys.argv[3] if len(sys.argv) > 3 else None)
    axml = pyaxml.AXML()
    axml.from_xml(etree.parse(src).getroot())
    with open(dst, "wb") as f:
        f.write(patch_refs(axml.pack(), ids))


if __name__ == "__main__":
    main()
