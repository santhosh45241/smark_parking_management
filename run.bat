@echo off
title Smart Parking Lot Management System
setlocal

if exist "target\smart-parking-system.jar" (
    echo Starting Smart Parking Lot Management System...
    java -jar "target\smart-parking-system.jar"
    goto :eof
)

echo Runnable JAR not found at target\smart-parking-system.jar.
echo Building project with Maven first...
where mvn >nul 2>&1
if %errorlevel%==0 (
    call mvn clean package -DskipTests
) else if exist "%USERPROFILE%\.maven\maven-3.10.3\bin\mvn.cmd" (
    call "%USERPROFILE%\.maven\maven-3.10.3\bin\mvn.cmd" clean package -DskipTests
) else (
    echo Maven not found on PATH.
    pause
    exit /b 1
)
if errorlevel 1 (
    echo Build failed. Ensure Maven and Java 17+ are installed.
    pause
    exit /b 1
)

java -jar "target\smart-parking-system.jar"
