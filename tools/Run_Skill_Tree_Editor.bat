@echo off
setlocal
cd /d "%~dp0.."

where py >nul 2>nul
if not errorlevel 1 (
    py -3 "%~dp0skill_tree_editor.py" %*
) else (
    where python >nul 2>nul
    if errorlevel 1 (
        echo Python 3 was not found. Install Python 3 and ensure the py launcher or python is on PATH.
        pause
        exit /b 1
    ) else (
        python "%~dp0skill_tree_editor.py" %*
    )
)

if errorlevel 1 pause
exit /b %errorlevel%
