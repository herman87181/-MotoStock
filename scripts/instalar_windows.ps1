param(
    [string]$Repo = $(if ($env:MOTOSTOCK_REPO) { $env:MOTOSTOCK_REPO } else { "herman87181/-MotoStock" }),
    [string]$Destino = (Join-Path $env:LOCALAPPDATA "Programs\MotoStockLite"),
    [switch]$NoLanzar
)

$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$asset = "MotoStock-Lite-Windows-x64.zip"
$url = "https://github.com/$Repo/releases/latest/download/$asset"
$tmp = Join-Path $env:TEMP ("motostock-lite-" + [guid]::NewGuid().ToString("N"))
$zip = Join-Path $tmp $asset

Write-Host "Descargando MotoStock Lite para Windows desde $Repo ..."

try {
    New-Item -ItemType Directory -Path $tmp -Force | Out-Null
    Invoke-WebRequest -Uri $url -OutFile $zip -UseBasicParsing

    if (Test-Path $Destino) {
        Remove-Item -Path $Destino -Recurse -Force
    }
    New-Item -ItemType Directory -Path $Destino -Force | Out-Null
    Expand-Archive -Path $zip -DestinationPath $Destino -Force

    $exe = Join-Path $Destino "motostock_lite.exe"
    if (-not (Test-Path $exe)) {
        throw "No se encontro motostock_lite.exe despues de descomprimir."
    }

    Write-Host "Instalado en: $Destino"
    if (-not $NoLanzar) {
        Start-Process -FilePath $exe -WorkingDirectory $Destino
    }
}
finally {
    Remove-Item -Path $tmp -Recurse -Force -ErrorAction SilentlyContinue
}
