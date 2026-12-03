"""Compile AndroidManifest.xml (text) to binary AXML. Usage: mkmanifest.py in.xml out.bin"""
import sys
import pyaxml
from lxml import etree

root = etree.parse(sys.argv[1]).getroot()
axml = pyaxml.AXML()
axml.from_xml(root)
with open(sys.argv[2], "wb") as f:
    f.write(axml.pack())
