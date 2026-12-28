"""Writes src/main/resources/app/aerobuds/shared/words.properties, the English texts the shared brands' rows need.

Run from this folder with the path of PairFree's strings.xml (android/app/src/main/res/values/strings.xml). It keeps
the entries whose names occur in the row tables and in the code that builds words from numbers.
"""
import glob, re, sys
import xml.etree.ElementTree as ET

CORE = "../pairfree/core/src/main/kotlin/io/github/omegadestroyer/pairfree/"
OUT = "src/main/resources/app/aerobuds/shared/words.properties"

files = glob.glob(CORE + "rows/*.kt") + [CORE + "brands/RowFormats.kt"]
used = {n for f in files for n in re.findall(r"[a-z][a-z0-9_]*", open(f, encoding="utf-8").read())}


def text(entry):
    s = "".join(entry.itertext())
    s = re.sub(r"\\u([0-9a-fA-F]{4})", lambda m: chr(int(m[1], 16)), s)
    s = re.sub(r"\\(.)", lambda m: "\n" if m[1] == "n" else m[1], s)
    s = re.sub(r"\s+", " ", s).strip()
    # Aerobuds is the app these texts now speak about, and its texts have no long dashes.
    return s.replace("PairFree", "Aerobuds").replace("\u2014", "-")


def escape(s):
    s = s.replace("\\", "\\\\")
    return "".join(c if ord(c) < 128 else "\\u%04x" % ord(c) for c in s)


words = {e.get("name"): text(e) for e in ET.parse(sys.argv[1]).getroot() if e.tag == "string"}
with open(OUT, "w", encoding="ascii", newline="\n") as out:
    out.write("# Written by headsets/words.py from PairFree's strings.xml (GPL-3.0). Do not edit by hand.\n")
    for name in sorted(used & words.keys()):
        out.write(f"{name}={escape(words[name])}\n")
