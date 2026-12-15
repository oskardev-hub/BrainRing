@echo off
setlocal
cd /d "%~dp0"
title BrainRing USB
if not exist "BrainRing_USB.html" exit /b 1
powershell.exe -NoProfile -Command "$page=(Resolve-Path -LiteralPath './BrainRing_USB.html').Path; $edge=Join-Path ${env:ProgramFiles(x86)} 'Microsoft/Edge/Application/msedge.exe'; Write-Host 'BrainRing USB - connect the lamp. Close this window to stop.'; $last=$false; while ($true) { $found=[bool](Get-CimInstance -ClassName Win32_SerialPort -Filter 'Name IS NOT NULL' | Where-Object {$_.PNPDeviceID -like 'USB\VID_303A&PID_1001*'}); if ($found -and !$last) { if(Test-Path -LiteralPath $edge){Start-Process -FilePath $edge -ArgumentList ([Uri]::new($page).AbsoluteUri)}else{Start-Process -FilePath $page} }; $last=$found; Start-Sleep -Seconds 2 }"
