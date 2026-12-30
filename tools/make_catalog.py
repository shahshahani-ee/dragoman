"""Regenerates app/src/main/assets/languages.json: what can be spoken and translated, and the files that takes.

usage: python tools/make_catalog.py <tinyasr catalog.json> <tinyasr tree> <translation.json>

The two catalogs are those of the TinyASR repository (speech/assets/catalog.json and
android/app/src/main/assets/translation.json there). The tree is the current one of the tinyasr repository:
https://api.github.com/repos/dkaraush/tinyasr/git/trees/<commit>?recursive=1
"""
import json
import pathlib
import sys

# what tinylid (native/assets/tinylid.bin.gz) can tell apart: its Model::languages()
SOUNDS = set("""af am ar as az ba be bg bn bs ca ku-Sorani cs da de el en es et fa fi fr gu he hi hr hu hy id is it ja ka
kk km ku-Kurmanji kn ko ky lo lt lv mk ml mn mr ms my ne nl no or pa pl pt ro ru si sk sl sq sr sv sw ta te tg th tk tl
tr tt uk ur uz vi yue zh""".split())
# where tinytranslate and tinyasr name the same thing differently
RECOGNIZED = {"sr-Latn": "sr_latn", "uz": "uz-Latn", "no": "no-Bokmål", "ku": "ku-Kurmanji"}
SOUND = {"ku": "ku-Kurmanji"}


def read(path: str) -> dict:
    return json.loads(pathlib.Path(path).read_text(encoding="utf-8"))


def main() -> None:
    speech, tree, translation = (read(path) for path in sys.argv[1:])
    blobs = {x["path"]: x for x in tree["tree"]}
    models, languages, left_out = {}, [], []
    for lang in translation["languages"]:
        spoken = RECOGNIZED.get(lang["code"], lang["code"])
        # the model most dedicated to the language
        having = sorted((m for m in speech["models"] if any(x["code"] == spoken for x in m["langs"])), key=lambda m: len(m["langs"]))
        sound = SOUND.get(lang["pack"], lang["pack"])
        if not having or sound not in SOUNDS:
            left_out.append(lang["code"])
            continue
        model = having[0]["id"]
        blob = blobs[f"models/{model}.tzf.gz"]
        models[model] = {"id": model, "bytes": blob["size"], "blob": blob["sha"]}
        languages.append({**lang, "model": model, "recognized": spoken, "sound": sound})
    packs = {p for x in languages for p in (x["pack"], f"{x['pack']}_in", f"{x['pack']}_out")} | {"core"}
    out = {
        "speech": {"commit": tree["sha"], "files": sorted(models.values(), key=lambda m: m["id"])},
        "translation": {"commit": translation["commit"], "files": [p for p in translation["parts"] if p["id"] in packs]},
        "languages": languages,
    }
    path = pathlib.Path(__file__).parent.parent / "app/src/main/assets/languages.json"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(out, ensure_ascii=False, indent=1) + "\n", encoding="utf-8", newline="\n")
    print(f"{len(languages)} languages, {len(models)} recognizers, {len(out['translation']['files'])} translation files; without speech: {left_out}")


main()
