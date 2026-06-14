@echo off
rem lionClient launcher (Windows). Requires a Java 21+ runtime on PATH.
cd /d "%~dp0"
java -jar lionclient-launcher.jar %*
