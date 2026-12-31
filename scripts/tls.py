from pathlib import Path
import re

desktop = Path("opencode/packages/desktop")
for folder in ("apps/desktop", "crates/*", "features/*"):
    for package in desktop.glob(folder):
        manifest = package / "Cargo.toml"
        if not manifest.exists():
            continue
        changed = False
        for src in (package / "src").rglob("*.rs"):
            old = src.read_text()
            new = re.sub(r"(?m)^(\s*)(?:std::)?thread_local!", r"\1rune_core::tls::thread_local!",old)
            new = new.replace("std::thread::LocalKey", "rune_core::tls::LocalKey")
            new = new.replace(", thread::LocalKey};", "};\nuse rune_core::tls::LocalKey;")
            if old != new:
                src.write_text(new)
                changed = True
        if changed and "[dependencies.rune-core]" not in manifest.read_text() and not re.search(r"(?m)^rune-core[. ]", manifest.read_text()):
            with manifest.open("a") as out:
                out.write("\n[dependencies.rune-core]\nworkspace = true\n")
