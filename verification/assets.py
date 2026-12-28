"""Verify the embedded model manifest, or refresh it after an intentional replacement."""
from pathlib import Path
import argparse, hashlib

parser = argparse.ArgumentParser()
parser.add_argument("--update", action="store_true")
args = parser.parse_args()
assets = Path(__file__).resolve().parents[1] / "app/src/main/assets"
models = assets / "models"
index = assets / "index.tsv"
files = {"asr/model.int8.onnx", "asr/tokens.txt", "precision/hy-mt.gguf"}
for lang in ("en", "ja"):
    files.update(f"{lang}/{name}" for name in (
        "config.json", "model.bin", "shared_vocabulary.json", "source.spm", "target.spm"))
rows = []
for name in sorted(files):
    path = models / name
    digest = hashlib.sha256()
    with path.open("rb") as src:
        for chunk in iter(lambda: src.read(1024 * 1024), b""):
            digest.update(chunk)
    rows.append(f"{name}\t{path.stat().st_size}\t{digest.hexdigest()}\n")
expected = "".join(rows)
if args.update:
    index.write_text(expected, encoding="utf-8")
if index.read_text(encoding="utf-8") != expected:
    raise SystemExit("Unexpected model data, verify sources before rebuilding")
print(f"Verified {len(rows)} assets")
