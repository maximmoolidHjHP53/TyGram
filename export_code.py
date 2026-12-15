import os

root_dir = os.path.expanduser("~/TyGram")
out_path = "/storage/emulated/0/Download/TyGram_Full_Source_Code.txt"

skip_dirs = {
    ".git", ".gradle", ".cxx", "build", "target",
    "node_modules", "dist", "venv", "__pycache__", "jniLibs", ".temp"
}
skip_exts = {
    ".so", ".ttf", ".otf", ".png", ".jpg", ".jpeg",
    ".webp", ".zip", ".apk", ".jar", ".class", ".lock", ".jks"
}
skip_files = {"package-lock.json", "Cargo.lock", "export_code.py"}

files = []
for dp, dn, fn in os.walk(root_dir):
    dn[:] = sorted([d for d in dn if d not in skip_dirs])
    for f in sorted(fn):
        if f not in skip_files and os.path.splitext(f)[1].lower() not in skip_exts:
            fp = os.path.join(dp, f)
            files.append((os.path.relpath(fp, root_dir), fp))

with open(out_path, "w", encoding="utf-8") as out:
    out.write(f"TYGRAM COMPLETE MULTI-LANGUAGE CODEBASE ({len(files)} FILES)\n")
    out.write("=" * 65 + "\n\n")
    out.write("FILE TREE:\n")
    for rp, _ in files:
        out.write(f" - {rp}\n")
    out.write("\n" + "=" * 65 + "\n\n")

    for rp, fp in files:
        out.write(f"\n==================== FILE: {rp} ====================\n")
        with open(fp, "r", encoding="utf-8") as src:
            c = src.read()
        out.write(c if c.endswith("\n") else c + "\n")
        out.write(f"==================== END FILE: {rp} ====================\n")

total_lines = sum(1 for _ in open(out_path, "r", encoding="utf-8"))
size_kb = os.path.getsize(out_path) / 1024
print(f"SUCCESS: Exported {len(files)} files ({total_lines} lines, {size_kb:.1f} KB)")
print(f"Saved to: {out_path}")
