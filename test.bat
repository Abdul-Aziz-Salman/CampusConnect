@echo off
cd /d "%~dp0"
if not exist out mkdir out
javac -d out -sourcepath src/main/java src/main/java/com/campusconnect/Main.java
if errorlevel 1 pause & exit /b 1
javac -cp out -d out -sourcepath src/test/java src/test/java/com/campusconnect/Tests.java
if errorlevel 1 pause & exit /b 1
java -cp out com.campusconnect.Tests
pause
