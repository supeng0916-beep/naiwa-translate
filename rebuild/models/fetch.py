"""Download only pinned public upstream model inputs. No API keys are needed."""
from pathlib import Path
from urllib.request import Request, urlopen
import hashlib, json, shutil
def digest(p):
    with p.open("rb") as inp:
        return hashlib.file_digest(inp, "sha256").hexdigest()
for lang, item in json.loads(Path("upstream.json").read_text()).items():
    folder = Path("org-"+lang)
    folder.mkdir(exist_ok=True)
    for name, expected in item["files"].items():
        path = folder/name
        if not path.exists():
            url = "https://huggingface.co/{repo}/resolve/{revision}/".format(**item)+name
            print("Fetching", path, flush=True)
            tmp = path.with_name(path.name+".part")
            with urlopen(Request(url), timeout=90) as inp, tmp.open("wb") as sink:
                shutil.copyfileobj(inp, sink)
            if digest(tmp) != expected:
                raise ValueError("SHA-256 mismatch for "+str(tmp))
            tmp.rename(path)
        if digest(path) != expected:
            raise ValueError("Unexpected local file "+str(path))
