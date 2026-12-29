import os, re, shutil, sys

ROOT = "app/src/main"
SKIP_DIRS = {"values", "anim", "animator", "menu", "raw", "xml"}
SKIP_FILES = {"LinkaColorPickerOverlay.java"}

# Mapeamento conservador baseado no seu grep (evita trocar cor de texto cegamente)
DARK_MAP = {
    "#ffffff": "#000000",
    "#f5f5f5": "#16181c",
    "#e9eef4": "#16181c",
    "#e5e8ec": "#16181c",
    "#e3e8ee": "#16181c",
    "#e2e8f0": "#2f3336",
    "#e0e0e0": "#2f3336",
    "#151a21": "#000000",
    "#11161c": "#000000",
    "#14181c": "#000000",
    "#1e242b": "#111418",
    "#252e3a": "#16181c",
    "#0284c7": "#1d9bf0",
    "#00bcd4": "#1d9bf0",
}

EQUALIZE_MAP = {
    "#f5f5f5": "#f2f4f7",
    "#e9eef4": "#e2e8f0",
    "#e5e8ec": "#e2e8f0",
    "#e3e8ee": "#e2e8f0",
    "#151a21": "#14181c",
    "#11161c": "#14181c",
    "#252e3a": "#1e242b",
    "#00bcd4": "#0284c7",
}

HEX_RE = re.compile(r"#[0-9a-fA-F]{6,8}")
TEXT_HINT_RE = re.compile(r"(textColor|textLinkColor|tint|ColorStateList)", re.I)

def should_skip_file(path):
    parts = set(path.replace("\\", "/").split("/"))
    if parts & SKIP_DIRS:
        return True
    if os.path.basename(path) in SKIP_FILES:
        return True
    return False

def iter_targets():
    for base, dirs, files in os.walk(ROOT):
        dirs[:] = [d for d in dirs if d not in SKIP_DIRS]
        for f in files:
            if f.endswith(".java") or f.endswith(".xml"):
                p = os.path.join(base, f)
                if not should_skip_file(p):
                    yield p

def process_file(path, mode):
    with open(path, "r", encoding="utf-8", errors="ignore") as fh:
        content = fh.read()

    changes = 0
    skipped_text = 0

    def repl(match):
        nonlocal changes, skipped_text
        raw = match.group(0)
        low = raw.lower()[:7]

        # Pega o contexto imediato pra não estragar texto
        start = max(0, match.start() - 60)
        ctx = content[start:match.end() + 20]

        if mode == "dark":
            if low in DARK_MAP:
                if low == "#ffffff" and TEXT_HINT_RE.search(ctx):
                    skipped_text += 1
                    return raw
                target = DARK_MAP[low]
                if raw.lower() != target:
                    changes += 1
                    return target
        elif mode == "equalize":
            if low in EQUALIZE_MAP:
                target = EQUALIZE_MAP[low]
                if raw.lower() != target:
                    changes += 1
                    return target
        return raw

    new_content = HEX_RE.sub(repl, content)
    return new_content, changes, skipped_text

def main():
    print("Escolha o modo:")
    print("  1) Deixar como está (apenas auditar)")
    print("  2) Tema escuro (X Dark - conservador)")
    print("  3) Igualar paleta (normalizar tons do grep)")
    choice = input("> ").strip()

    if choice == "1":
        mode = "audit"
    elif choice == "2":
        mode = "dark"
    elif choice == "3":
        mode = "equalize"
    else:
        print("Opção inválida.")
        sys.exit(1)

    backup_dir = None
    if mode != "audit":
        backup_dir = f".linka_color_backup_{mode}"
        os.makedirs(backup_dir, exist_ok=True)

    total_changes = 0
    total_skipped = 0
    touched_files = 0

    for path in iter_targets():
        new_content, changes, skipped = process_file(path, mode)
        total_skipped += skipped
        if mode == "audit":
            if changes:
                print(f"{path}: {changes}")
        elif changes > 0:
            rel = os.path.relpath(path, ROOT)
            bak_path = os.path.join(backup_dir, rel)
            os.makedirs(os.path.dirname(bak_path), exist_ok=True)
            shutil.copy2(path, bak_path)
            with open(path, "w", encoding="utf-8") as fh:
                fh.write(new_content)
            touched_files += 1
            total_changes += changes
            print(f"[OK] {path} ({changes} trocas, {skipped} textos protegidos)")

    if mode != "audit":
        print(f"\nConcluído: {touched_files} arquivos, {total_changes} trocas, {total_skipped} protegidos.")
        print(f"Backup salvo em: {backup_dir}")
    else:
        print("\nAuditoria concluída (nenhum arquivo alterado).")

if __name__ == "__main__":
    main()
