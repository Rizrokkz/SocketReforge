# PyInstaller one-file Windows build for the Forgified skill tree editor.
from pathlib import Path

project_root = Path(SPECPATH).parent
resource_root = project_root / "src" / "main" / "resources"
custom_ui = resource_root / "Common" / "UI" / "Custom"
sample_tree = resource_root / "Server" / "character_path" / "skill_tree_editor.json"

a = Analysis(
    [str(project_root / "tools" / "skill_tree_editor.py")],
    pathex=[str(project_root)],
    binaries=[],
    datas=[
        (str(custom_ui), "ForgifiedEditorData/Common/UI/Custom"),
        (str(sample_tree), "ForgifiedEditorData"),
    ],
    hiddenimports=[],
    hookspath=[],
    hooksconfig={},
    runtime_hooks=[],
    excludes=[],
    noarchive=False,
    optimize=1,
)
pyz = PYZ(a.pure)
exe = EXE(
    pyz,
    a.scripts,
    a.binaries,
    a.datas,
    [],
    name="ForgifiedSkillTreeEditor",
    debug=False,
    bootloader_ignore_signals=False,
    strip=False,
    upx=False,
    console=False,
    disable_windowed_traceback=False,
    argv_emulation=False,
    target_arch=None,
    codesign_identity=None,
    entitlements_file=None,
)
