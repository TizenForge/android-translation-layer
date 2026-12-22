"""Writes members of a ZIP file on a web server to a folder: fetch-zip.py <url> <out dir> <member name>..."""
import io
import os
import sys
import urllib.request
import zipfile

BLOCK = 1 << 22


class Remote(io.RawIOBase):
    def __init__(self, url):
        self.url, self.position, self.start, self.data = url, 0, 0, b""
        with urllib.request.urlopen(urllib.request.Request(url, method="HEAD")) as reply:
            self.size = int(reply.headers["Content-Length"])

    def seekable(self):
        return True

    def readable(self):
        return True

    def tell(self):
        return self.position

    def seek(self, offset, whence=0):
        self.position = offset + (0, self.position, self.size)[whence]
        return self.position

    def read(self, count=-1):
        if count < 0:
            count = self.size - self.position
        count = min(count, self.size - self.position)
        if count <= 0:
            return b""
        offset = self.position - self.start
        if offset < 0 or offset + count > len(self.data):
            end = min(self.position + max(count, BLOCK), self.size) - 1
            request = urllib.request.Request(self.url, headers={"Range": "bytes=%d-%d" % (self.position, end)})
            with urllib.request.urlopen(request) as reply:
                self.data = reply.read()
            self.start, offset = self.position, 0
        self.position += count
        return self.data[offset : offset + count]


url, out, *names = sys.argv[1:]
with zipfile.ZipFile(Remote(url)) as archive:
    members = {os.path.basename(member): member for member in archive.namelist()}
    for name in names:
        with archive.open(members[name]) as source, open(os.path.join(out, name), "wb") as target:
            while block := source.read(BLOCK):
                target.write(block)
