$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

$repository = 'herman87181/-MotoStock'
$zipName = 'motostock-windows-x64.zip'
$checksumName = "$zipName.sha256"
$apiHeaders = @{
    Accept = 'application/vnd.github+json'
    'User-Agent' = 'MotoStock-Windows-Installer'
    'X-GitHub-Api-Version' = '2022-11-28'
}
$downloadHeaders = @{
    'User-Agent' = 'MotoStock-Windows-Installer'
}

try {
    Write-Host 'Buscando el release estable más reciente de MotoStock Desktop...'
    $releases = Invoke-RestMethod -Uri "https://api.github.com/repos/$repository/releases?per_page=100" -Headers $apiHeaders
    $release = $releases |
        Where-Object {
            $candidate = $_
            $assetNames = @($candidate.assets | ForEach-Object { $_.name })
            -not $candidate.draft -and
            -not $candidate.prerelease -and
            $assetNames -contains $zipName -and
            $assetNames -contains $checksumName
        } |
        Sort-Object -Property published_at -Descending |
        Select-Object -First 1
    if (-not $release) {
        throw 'No hay un GitHub Release estable de MotoStock Desktop con los assets esperados.'
    }

    $tag = [string]$release.tag_name
    $safeTag = [regex]::Replace($tag, '[^A-Za-z0-9._-]', '_')
    $zipAsset = $release.assets | Where-Object { $_.name -eq $zipName } | Select-Object -First 1
    $checksumAsset = $release.assets | Where-Object { $_.name -eq $checksumName } | Select-Object -First 1
    $downloadPrefix = "https://github.com/$repository/releases/download/"
    if (-not $zipAsset.browser_download_url.StartsWith($downloadPrefix, [StringComparison]::OrdinalIgnoreCase) -or
        -not $checksumAsset.browser_download_url.StartsWith($downloadPrefix, [StringComparison]::OrdinalIgnoreCase)) {
        throw 'Las URLs de descarga no pertenecen a los releases oficiales de MotoStock.'
    }

    $temporaryDirectory = Join-Path ([System.IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString('N'))
    $zipPath = Join-Path $temporaryDirectory $zipName
    $checksumPath = Join-Path $temporaryDirectory $checksumName
    $extractPath = Join-Path $temporaryDirectory 'extraido'

    New-Item -ItemType Directory -Path $temporaryDirectory | Out-Null
    Write-Host "Descargando MotoStock Desktop $tag..."
    Invoke-WebRequest -Uri $zipAsset.browser_download_url -OutFile $zipPath -Headers $downloadHeaders -UseBasicParsing
    Invoke-WebRequest -Uri $checksumAsset.browser_download_url -OutFile $checksumPath -Headers $downloadHeaders -UseBasicParsing

    $checksumContent = Get-Content -LiteralPath $checksumPath -Raw
    if ($checksumContent -notmatch '^\s*([A-Fa-f0-9]{64})\s+') {
        throw 'El archivo SHA-256 del release no tiene un formato válido.'
    }
    $expectedHash = $Matches[1].ToLowerInvariant()
    $actualHash = (Get-FileHash -LiteralPath $zipPath -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actualHash -ne $expectedHash) {
        throw 'La verificación SHA-256 falló. No se instalará el archivo descargado.'
    }

    Expand-Archive -LiteralPath $zipPath -DestinationPath $extractPath -Force
    $executable = Join-Path $extractPath 'motostock_desktop.exe'
    if (-not (Test-Path -LiteralPath $executable -PathType Leaf)) {
        throw 'El paquete descargado no contiene motostock_desktop.exe.'
    }
    if (-not (Test-Path -LiteralPath (Join-Path $extractPath 'data/flutter_assets') -PathType Container)) {
        throw 'El paquete descargado no contiene los recursos de Flutter.'
    }

    $installDirectory = Join-Path $env:LOCALAPPDATA "Programs\MotoStock\$safeTag"
    New-Item -ItemType Directory -Force -Path $installDirectory | Out-Null
    Copy-Item -Path (Join-Path $extractPath '*') -Destination $installDirectory -Recurse -Force
    $installedExecutable = Join-Path $installDirectory 'motostock_desktop.exe'
    if (-not (Test-Path -LiteralPath $installedExecutable -PathType Leaf)) {
        throw 'No se pudo completar la instalación de MotoStock.'
    }

    $startMenu = Join-Path $env:APPDATA 'Microsoft\Windows\Start Menu\Programs'
    New-Item -ItemType Directory -Force -Path $startMenu | Out-Null
    $shortcutPath = Join-Path $startMenu 'MotoStock.lnk'
    $shell = New-Object -ComObject WScript.Shell
    $shortcut = $shell.CreateShortcut($shortcutPath)
    $shortcut.TargetPath = $installedExecutable
    $shortcut.WorkingDirectory = $installDirectory
    $shortcut.IconLocation = $installedExecutable
    $shortcut.Description = 'MotoStock para Windows'
    $shortcut.Save()

    Write-Host "MotoStock $tag quedó instalado para este usuario."
    Write-Host "Acceso directo: $shortcutPath"
    Write-Host "Ejecutable: $installedExecutable"
}
catch {
    Write-Error "No se pudo instalar MotoStock: $($_.Exception.Message)"
    throw
}
finally {
    if ($temporaryDirectory -and (Test-Path -LiteralPath $temporaryDirectory)) {
        Remove-Item -LiteralPath $temporaryDirectory -Recurse -Force
    }
}
