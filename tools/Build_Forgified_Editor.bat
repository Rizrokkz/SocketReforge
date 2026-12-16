@echo off
setlocal
cd /d "%~dp0.."

where python >nul 2>nul
if not errorlevel 1 (
    set "PY_CMD=python"
) else (
    where py >nul 2>nul
    if errorlevel 1 (
        echo Python 3 is needed only to build the EXE. It is not needed to run the finished EXE.
        pause
        exit /b 1
    )
    set "PY_CMD=py -3"
)

%PY_CMD% -c "import tkinter" >nul 2>nul
if errorlevel 1 (
    echo This Python installation does not include Tkinter. Install Python with Tcl/Tk support to build the EXE.
    pause
    exit /b 1
)

%PY_CMD% -c "import PyInstaller" >nul 2>nul
if errorlevel 1 (
    echo Installing the EXE build dependency...
    %PY_CMD% -m pip install --user -r tools\requirements-editor-build.txt
    if errorlevel 1 (
        pause
        exit /b 1
    )
)

%PY_CMD% -m PyInstaller --noconfirm --clean --distpath tools\dist --workpath build\forgified-editor-pyinstaller tools\ForgifiedSkillTreeEditor.spec
if errorlevel 1 (
    pause
    exit /b 1
)

echo.
echo Created tools\dist\ForgifiedSkillTreeEditor.exe
pause
