@echo off
cd /d "%~dp0"
where py >nul 2>nul && (py -3 Waylog.py) || (python Waylog.py)
if errorlevel 1 pause
