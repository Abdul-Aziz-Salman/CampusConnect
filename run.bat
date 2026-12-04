@echo off
cd /d "%~dp0"
if not exist out mkdir out
echo Compiling CampusConnect Java source...
javac -d out -sourcepath src/main/java src/main/java/com/campusconnect/Main.java
if errorlevel 1 (
  echo.
  echo Compilation failed. Check the error above.
  pause
  exit /b 1
)
echo.
echo Starting CampusConnect...
java -cp out com.campusconnect.Main
pause
