# Prevzeti dat z cloudu na pocitaci.
#
# Cerstva data (akce, ligy, Max Battle, raidy, Rocket) stahuje GitHub sam a
# uklada je do vetve `data-obnova`, i kdyz je pocitac vypnuty. Tahle uloha si
# je po zapnuti pocitace vezme: tools\prevzit_z_cloudu.py porovna data, novejsi
# prevezme, projede audit dat a prestavi TESTOVACI appku. Engine ani produkce
# se nemeni a nic se nevraci ze zalohy.
#
# Bezi skryte (pythonw), takze nic neblika na plose. Spusti se po prihlaseni
# (s tri minuty zpozdenim kvuli siti) a pak rano a vecer, kdyz cloud dobehne.
# Kdyz pocitac v dany cas nebezel, uloha se dohoni po zapnuti.
#
# Registrace:   powershell -ExecutionPolicy Bypass -File tools\naplanovat_cloud.ps1
# Zruseni:      ... \naplanovat_cloud.ps1 -Odebrat
# Zkusit hned:  ... \naplanovat_cloud.ps1 -Ted     (v okne, s vypisem)
# Jen zjistit:  ... \naplanovat_cloud.ps1 -Ted -JenZjistit

param(
    [switch]$Odebrat,
    [switch]$Ted,
    [switch]$JenZjistit
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$nazev = "PokemonTracker - data z cloudu"
$skript = Join-Path $root "tools\prevzit_z_cloudu.py"

if (-not (Test-Path $skript)) {
    Write-Host "Nenasel jsem $skript" -ForegroundColor Red
    exit 1
}

if ($Odebrat) {
    try {
        Unregister-ScheduledTask -TaskName $nazev -Confirm:$false -ErrorAction Stop
        Write-Host "Uloha '$nazev' odebrana." -ForegroundColor Yellow
    } catch {
        Write-Host "Uloha '$nazev' zaregistrovana nebyla, neni co odebirat."
    }
    exit 0
}

$python = (Get-Command python -ErrorAction SilentlyContinue).Source
if (-not $python) {
    Write-Host "Nenasel jsem python v PATH." -ForegroundColor Red
    exit 1
}

if ($Ted) {
    Write-Host "Zkousim spustit rovnou (bez registrace)..." -ForegroundColor Cyan
    $argy = @()
    if ($JenZjistit) { $argy += "--jen-zjistit" }
    & $python $skript @argy
    exit $LASTEXITCODE
}

# pythonw lezi vedle pythonu a nema okno konzole.
$pythonw = Join-Path (Split-Path -Parent $python) "pythonw.exe"
if (-not (Test-Path $pythonw)) {
    Write-Host "Nenasel jsem pythonw.exe vedle $python" -ForegroundColor Red
    exit 1
}

$akce = New-ScheduledTaskAction -Execute $pythonw -Argument "`"$skript`"" -WorkingDirectory $root

$poPrihlaseni = New-ScheduledTaskTrigger -AtLogOn -User $env:USERNAME
$poPrihlaseni.Delay = "PT3M"
$rano = New-ScheduledTaskTrigger -Daily -At "07:30"
$vecer = New-ScheduledTaskTrigger -Daily -At "18:30"

# IgnoreNew: kdyz uz jeden beh jede, dalsi se nezalozi. StartWhenAvailable:
# zmeskany cas se dohoni po zapnuti. Na baterii bezi taky, je to jedno
# stazeni z gitu a kratky audit.
$nastaveni = New-ScheduledTaskSettingsSet -StartWhenAvailable `
    -DontStopIfGoingOnBatteries -AllowStartIfOnBatteries `
    -MultipleInstances IgnoreNew -RunOnlyIfNetworkAvailable `
    -ExecutionTimeLimit (New-TimeSpan -Minutes 20)

Register-ScheduledTask -TaskName $nazev -Action $akce `
    -Trigger @($poPrihlaseni, $rano, $vecer) -Settings $nastaveni `
    -Description "Prevezme cerstva data z cloudu (vetev data-obnova), zkontroluje je a prestavi TEST appku" -Force | Out-Null

Write-Host ""
Write-Host "Hotovo. Uloha '$nazev' pobezi skryte po prihlaseni a denne v 07:30 a 18:30." -ForegroundColor Green
Write-Host "  Prevezme jen novejsi data, projede audit a prestavi TEST appku."
Write-Host "  Engine ani produkce se nemeni. Prubeh se zapisuje do zalohy\cloud.txt."
