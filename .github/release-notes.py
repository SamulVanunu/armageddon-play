#!/usr/bin/env python3
"""yenilikler.json içinden verilen sürümün notunu, uygulamanın beklediği
<!-- tr --> / <!-- en --> + ### başlık biçiminde üretir.
Kullanım: release-notes.py 1.3.2
"""
import json
import os
import sys

version = sys.argv[1] if len(sys.argv) > 1 else ""
path = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res", "raw", "yenilikler.json")
data = json.load(open(path, encoding="utf-8"))
entry = next((e for e in data if e.get("v") == version), None)

if entry is None:
    # Not bulunamazsa boş bırak; sürüm yine de oluşur.
    print(f"Armageddon Play {version}")
    sys.exit(0)


def section(title, items):
    return (f"### {title}\n" + "\n".join("- " + x for x in items) + "\n") if items else ""


out = "<!-- tr -->\n"
out += section("Eklenenler", entry["tr"]["a"]) + section("Değişenler", entry["tr"]["c"]) + section("Düzeltilenler", entry["tr"]["f"])
out += "<!-- en -->\n"
out += section("Added", entry["en"]["a"]) + section("Changed", entry["en"]["c"]) + section("Fixed", entry["en"]["f"])
print(out)
