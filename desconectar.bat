@echo off
rem Desconecta el telefono (o emulador) del backend del PC: quita las redirecciones de los 3 microservicios.
rem Sirve para mostrar que la app avisa cuando no esta enlazada con el backend.
rem Para volver a conectar, ejecuta conectar.bat.

set ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe
if not exist "%ADB%" set ADB=adb

"%ADB%" reverse --remove tcp:8081 >nul 2>&1
"%ADB%" reverse --remove tcp:8082 >nul 2>&1
"%ADB%" reverse --remove tcp:8083 >nul 2>&1

echo Desconectado. Redirecciones activas (deberia quedar vacio):
"%ADB%" reverse --list
echo.
echo La app ya no esta enlazada con el backend: al iniciar sesion o sincronizar mostrara
echo "Sin conexion: la app no esta enlazada con el backend..."
echo Para volver a conectar, ejecuta conectar.bat.
pause
exit /b 0
