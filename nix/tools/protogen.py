"""Writes the ProtoOutputStream constants of .proto files as Java: protogen.py <source root> <out dir> <file.proto>...

The output is the output of protoc-gen-javastream of AOSP. It has the constants that the dumpDebug methods use and no parser.
Imports are found below the source root, with and without the prefix "frameworks/base/".
"""
import os
import re
import sys

TYPES = ["", "double", "float", "int64", "uint64", "int32", "fixed64", "fixed32", "bool", "string", "group", "message", "bytes", "uint32", "enum", "sfixed32", "sfixed64", "sint32", "sint64"]
TOKEN = re.compile(r'"(?:[^"\\]|\\.)*"|[A-Za-z_][\w.]*|\.[A-Za-z_][\w.]*|-?\d\w*|\S')


class File:
    def __init__(self, text):
        text = re.sub(r"//[^\n]*|/\*.*?\*/", " ", text, flags=re.S)
        self.tokens = TOKEN.findall(text)
        self.at = 0
        self.package = ""
        self.options = {}
        self.imports = []
        self.body = self.block(top=True)

    def next(self):
        self.at += 1
        return self.tokens[self.at - 1]

    def skip(self):
        depth = 0
        while True:
            token = self.next()
            if token in "{[(":
                depth += 1
            elif token in "}])":
                depth -= 1
                if depth == 0 and token == "}" and (self.at == len(self.tokens) or self.tokens[self.at] != ";"):
                    return
            elif token == ";" and depth == 0:
                return

    def block(self, top=False):
        entries = []
        while self.at < len(self.tokens):
            token = self.next()
            if token == "}":
                break
            if token == ";":
                continue
            if token == "message":
                name = self.next()
                self.next()
                entries.append(("message", name, self.block()))
            elif token == "enum":
                name = self.next()
                self.next()
                entries.append(("enum", name, self.enum()))
            elif token == "oneof":
                self.next()
                self.next()
                entries += self.block()
            elif top and token == "package":
                self.package = self.next()
                self.skip()
            elif top and token == "import":
                path = self.next()
                entries_path = self.next() if path in ("public", "weak") else path
                self.imports.append(entries_path.strip('"'))
                self.skip()
            elif top and token == "option" and self.tokens[self.at] != "(":
                name = self.next()
                self.next()
                self.options[name] = self.next().strip('"')
                self.skip()
            elif token in ("option", "reserved", "extensions", "extend", "syntax", "service", "rpc"):
                self.skip()
            else:
                label = token if token in ("optional", "required", "repeated") else ""
                kind = self.next() if label else token
                name = self.next()
                self.next()
                number = int(self.next(), 0)
                packed = False
                begin = self.at
                self.skip()
                packed = "packed" in self.tokens[begin : self.at] and "true" in self.tokens[begin : self.at]
                entries.append(("field", name, (label, kind, number, packed)))
        return entries

    def enum(self):
        values = []
        while True:
            token = self.next()
            if token == "}":
                return values
            if token in ("option", "reserved"):
                self.skip()
            elif token != ";":
                self.next()
                values.append((token, int(self.next(), 0)))
                self.skip()


class Generator:
    def __init__(self, root):
        self.root = root
        self.files = {}
        self.names = {}

    def load(self, path):
        for candidate in (path, path.removeprefix("frameworks/base/"), os.path.relpath(path, self.root)):
            full = os.path.join(self.root, candidate)
            if os.path.exists(full):
                break
        else:
            return None
        full = os.path.normpath(full)
        if full not in self.files:
            with open(full, encoding="utf-8") as f:
                parsed = self.files[full] = File(f.read())
            self.declare(parsed.body, parsed.package)
            for name in parsed.imports:
                self.load(name)
        return self.files[full]

    def declare(self, body, scope):
        for kind, name, content in body:
            if kind != "field":
                self.names[scope + "." + name] = kind
                if kind == "message":
                    self.declare(content, scope + "." + name)

    def resolve(self, kind, scope):
        if kind in TYPES:
            return kind
        if kind.startswith("."):
            return self.names.get(kind[1:], "message")
        while True:
            if scope + "." + kind in self.names:
                return self.names[scope + "." + kind]
            if "." not in scope:
                return self.names.get(kind, "message")
            scope = scope.rsplit(".", 1)[0]

    def constants(self, values, indent):
        return ["%spublic static final int %s = %d;" % (indent, name, value) for name, value in values]

    def message(self, name, body, scope, indent, modifiers):
        scope += "." + name
        lines = ["%spublic %sfinal class %s {" % (indent, modifiers, name)]
        for kind, inner, content in body:
            if kind == "enum":
                lines += self.constants(content, indent + "\t")
            elif kind == "message":
                lines += self.message(inner, content, scope, indent + "\t", "static ")
            else:
                label, kind, number, packed = content
                kind = self.resolve(kind, scope)
                count = 5 if packed else 2 if label == "repeated" else 1
                value = count << 40 | TYPES.index(kind) << 32 | number
                lines.append("%s\tpublic static final long %s = 0x%016xL;" % (indent, constant(inner), value))
        return lines + [indent + "}"]

    def generate(self, path, out):
        file = self.load(path)
        package = file.options.get("java_package", file.package)
        multiple = file.options.get("java_multiple_files") == "true"
        outer, classes = [], {}
        for kind, name, content in file.body:
            if kind == "enum":
                outer += self.constants(content, "\t")
            elif multiple:
                classes[name] = self.message(name, content, file.package, "", "")
            else:
                outer += self.message(name, content, file.package, "\t", "static ")
        if outer:
            base = "".join(part[:1].upper() + part[1:] for part in re.split(r"[_\-]", os.path.basename(path)[: -len(".proto")]))
            name = file.options.get("java_outer_classname", base)
            classes[name] = ["public final class %s {" % name, *outer, "}"]
        for name, lines in classes.items():
            folder = os.path.join(out, package.replace(".", "/"))
            os.makedirs(folder, exist_ok=True)
            with open(os.path.join(folder, name + ".java"), "w") as f:
                f.write("package %s;\n\n%s\n" % (package, "\n".join(lines)))


def constant(name):
    """The rule of protoc-gen-javastream: an underscore goes before each capital letter that starts a word."""
    result = ""
    for i, c in enumerate(name):
        if c.isupper() and i and name[i - 1] != "_" and not (name[i - 1].isupper() and (i + 1 == len(name) or not name[i + 1].islower())):
            result += "_"
        result += c.upper()
    return result


if __name__ == "__main__":
    if len(sys.argv) < 4:
        sys.exit(__doc__)
    generator = Generator(sys.argv[1])
    for file_path in sys.argv[3:]:
        generator.generate(file_path, sys.argv[2])
