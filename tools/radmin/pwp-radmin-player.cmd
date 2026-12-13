@echo off
rem PWP через Radmin VPN (временно): проброс 127.0.0.1:8080 и 127.0.0.1:25565 на ПК владельца сервера.
rem Лаунчер PWP в режиме «Локальный стенд» ходит на 127.0.0.1, отсюда соединение уходит владельцу по Radmin.
rem Выключить: запустить ещё раз и выбрать 2. Подробно — docs\RADMIN_PLAYTEST.md.
chcp 65001 >nul
setlocal EnableDelayedExpansion

net session >nul 2>&1
if errorlevel 1 (
    echo Нужны права администратора - подтвердите окно Windows.
    powershell -NoProfile -Command "Start-Process -Verb RunAs -FilePath '%~f0'"
    exit /b
)

rem порты: core (вход в лаунчер) и лобби; матчи идут напрямую на адрес владельца
set PORTS=8080 25565

echo.
echo  PWP через Radmin VPN
echo  1 - включить (нужен адрес владельца из Radmin, например 26.12.34.56)
echo  2 - выключить и всё убрать
echo  3 - проверить
echo.
set /p CH="Выберите 1, 2 или 3: "
if "%CH%"=="1" goto on
if "%CH%"=="2" goto off
if "%CH%"=="3" goto status
goto end

:on
set /p IP="Адрес владельца в Radmin: "
powershell -NoProfile -Command "$ip=$null; if (-not [Net.IPAddress]::TryParse('%IP%'.Trim(), [ref]$ip) -or $ip.AddressFamily -ne 'InterNetwork') { exit 1 }"
if errorlevel 1 (
    echo Это не адрес вида 26.12.34.56
    goto end
)
sc query iphlpsvc | find "RUNNING" >nul
if errorlevel 1 (
    echo Запускаю службу Windows «Вспомогательная служба IP» - без неё проброс не работает...
    sc config iphlpsvc start= auto >nul
    net start iphlpsvc >nul
)
for %%P in (%PORTS%) do (
    netstat -ano -p TCP | findstr /R /C:"127\.0\.0\.1:%%P .*LISTENING" /C:"0\.0\.0\.0:%%P .*LISTENING" >nul
    if not errorlevel 1 (
        netsh interface portproxy show v4tov4 | findstr /R /C:"^127\.0\.0\.1  *%%P " >nul
        if errorlevel 1 (
            echo Порт %%P на этом ПК уже занят другой программой - закройте её ^(свой сервер Minecraft, Hamachi-прокси^) и повторите.
            goto end
        )
    )
)
for %%P in (%PORTS%) do (
    netsh interface portproxy add v4tov4 listenaddress=127.0.0.1 listenport=%%P connectaddress=%IP% connectport=%%P >nul
)
echo.
echo Готово. Теперь в лаунчере PWP: Настройки - Дополнительно - включить «Локальный стенд (127.0.0.1)»,
echo войти или зарегистрироваться и нажать «Играть».
goto status

:off
for %%P in (%PORTS%) do (
    netsh interface portproxy delete v4tov4 listenaddress=127.0.0.1 listenport=%%P >nul 2>&1
)
echo Проброс убран. В лаунчере PWP: Настройки - Дополнительно - выключить «Локальный стенд».
goto status

:status
echo.
echo Проброс сейчас:
netsh interface portproxy show v4tov4 | findstr /C:"127.0.0.1"
if errorlevel 1 echo   нет
goto end

:end
echo.
pause
