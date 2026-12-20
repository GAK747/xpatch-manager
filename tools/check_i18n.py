import os
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app" / "src" / "main" / "res"
DEFAULT = RES / "values" / "strings.xml"

ALLOWED = {
    "night", "notnight", "land", "port", "small", "normal", "large", "xlarge",
    "ldpi", "mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi", "nodpi", "tvdpi",
    "en", "en-rUS", "en-rGB", "zh", "zh-rCN", "zh-rTW", "zh-rHK", "ja", "ko",
    "ru", "in", "fr", "de", "es", "it", "pt", "pt-rBR", "pt-rPT", "ar", "tr",
    "vi", "th", "hi", "nl", "pl", "sv", "da", "no", "fi", "cs", "sk", "hu",
    "ro", "bg", "el", "uk", "fa", "iw", "he",
}

SIZE_RE = re.compile(r"(?:sw|w|h)\d+dp")
PLACEHOLDER_RE = re.compile(r"%(\d+\$)?[-+#0,]*\d*(?:\.\d+)?([a-zA-Z])")


def report(message):
    print("ERROR: " + message)


def strings_files():
    return sorted(RES.glob("values*/strings.xml"))


def load(path):
    try:
        tree = ET.parse(path)
    except ET.ParseError:
        return {}
    out = {}
    for elem in tree.getroot():
        if elem.tag != "string":
            continue
        name = elem.get("name")
        if name is None:
            continue
        out[name] = "".join(elem.itertext())
    return out


def rel(path):
    return path.relative_to(ROOT).as_posix()


def check_xml():
    ok = True
    for path in strings_files():
        try:
            ET.parse(path)
        except ET.ParseError as exc:
            report(f"{rel(path)}: XML parse failed: {exc}")
            ok = False
    return ok


def check_keys():
    default = load(DEFAULT)
    ok = True
    for path in strings_files():
        if path == DEFAULT:
            continue
        extra = sorted(set(load(path)) - set(default))
        if extra:
            report(f"{rel(path)}: extra key(s) not in default: {', '.join(extra)}")
            ok = False
    return ok


def placeholders(text):
    result = set()
    auto = 1
    for match in PLACEHOLDER_RE.finditer(text.replace("%%", "")):
        index, conversion = match.group(1), match.group(2)
        if index:
            result.add((index[:-1], conversion))
        else:
            result.add((str(auto), conversion))
            auto += 1
    return result


def check_placeholders():
    default = load(DEFAULT)
    ok = True
    for path in strings_files():
        if path == DEFAULT:
            continue
        target = load(path)
        for key in sorted(set(default) & set(target)):
            expected = placeholders(default[key])
            actual = placeholders(target[key])
            if expected != actual:
                report(
                    f"{rel(path)} key '{key}': placeholder mismatch; "
                    f"default={sorted(expected)} target={sorted(actual)}"
                )
                ok = False
    return ok


def check_dirs():
    ok = True
    if not RES.is_dir():
        report(f"{rel(RES)}: resources directory not found")
        return False
    for path in sorted(RES.iterdir()):
        if not path.is_dir() or not path.name.startswith("values-"):
            continue
        suffix = path.name[len("values-"):]
        if suffix in ALLOWED or SIZE_RE.fullmatch(suffix):
            continue
        report(f"{rel(path)}: directory suffix '{suffix}' not in whitelist")
        ok = False
    return ok


CHECKS = {
    "xml": check_xml,
    "keys": check_keys,
    "placeholders": check_placeholders,
    "dirs": check_dirs,
}


def main():
    if len(sys.argv) != 2 or sys.argv[1] not in CHECKS:
        print("usage: check_i18n.py {xml|keys|placeholders|dirs}")
        return 2
    return 0 if CHECKS[sys.argv[1]]() else 1


if __name__ == "__main__":
    sys.exit(main())
