"""Restore the six large or machine-built files omitted from the Git checkout."""
from argparse import ArgumentParser
from hashlib import sha256
from pathlib import Path
from tempfile import NamedTemporaryFile
from zipfile import BadZipFile, ZipFile

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "app/src/main"
MODELS = ("asr/model.int8.onnx", "en/model.bin", "ja/model.bin", "precision/hy-mt.gguf")
LIBS = {
    "libnaiwallm.so": (5273368, "2a5be4e15406fd134fb2e19c1370cd7899b3154dc606a9a09968a4a860298771"),
    "libzimumt.so": (2594856, "a437dad2a0850c14b440530e191c6f80b56cc8e51b9aba41e6b416364961cd4f"),
}


def resources():
    rows = (MAIN / "assets/index.tsv").read_text(encoding="utf-8").splitlines()
    models = {name: (int(size), digest) for name, size, digest in
              (line.split("\t") for line in rows)}
    for name in MODELS:
        yield "assets/models/" + name, *models[name]
    for name, (size, digest) in LIBS.items():
        yield "jniLibs/arm64-v8a/" + name, size, digest


def check(stream, size, expected, name, output=None):
    count = 0
    digest = sha256()
    for chunk in iter(lambda: stream.read(1024 * 1024), b""):
        count += len(chunk)
        if count > size:
            raise ValueError(f"{name} 大小异常")
        digest.update(chunk)
        if output is not None:
            output.write(chunk)
    if count != size or digest.hexdigest() != expected:
        raise ValueError(f"{name} 校验失败。请核对版本，已有文件不会被覆盖。")


def restore(archive):
    with ZipFile(archive) as package:
        source_zip = "Zimu/app/build.gradle" in package.namelist()
        for name, size, digest in resources():
            member = ("Zimu/app/src/main/" + name if source_zip
                      else name.replace("jniLibs/", "lib/", 1))
            dest = MAIN / name
            if dest.exists():
                with dest.open("rb") as current:
                    check(current, size, digest, name)
                print("已验证", name)
                continue
            if package.getinfo(member).file_size != size:
                raise ValueError(f"期望 0.5.0 原包，{member} 文件大小不符")
            dest.parent.mkdir(parents=True, exist_ok=True)
            with NamedTemporaryFile(dir=dest.parent, suffix=".part", delete=False) as tmp:
                path = Path(tmp.name)
                try:
                    with package.open(member) as src:
                        check(src, size, digest, name, tmp)
                    tmp.close()
                    path.chmod(0o755 if name.endswith(".so") else 0o644)
                    # Publish only complete, verified files. Never overwrite a local rebuild.
                    dest.hardlink_to(path)
                finally:
                    path.unlink(missing_ok=True)
            print("已还原", name)


if __name__ == "__main__":
    parser = ArgumentParser(description="从奶娃听译 0.5.0 APK 或完整源码 ZIP 离线恢复模型和动态库")
    parser.add_argument("archive", type=Path, help="完整 APK 或原始 Zimu 源码归档的路径")
    args = parser.parse_args()
    try:
        restore(args.archive)
    except (OSError, BadZipFile, KeyError, ValueError) as exc:
        parser.exit(1, f"无法还原资源，请检查版本和路径。{exc}\n")
    print("资源就绪。请运行 python3 verification/assets.py 校验全部模型。")
