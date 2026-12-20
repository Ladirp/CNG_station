# Stáhne zálohu tankování ze soukromého úložiště na GitHubu do složky data-zaloha na tomto PC.
# Spuštění: pravým tlačítkem na soubor -> Spustit pomocí PowerShellu
$ErrorActionPreference = 'Stop'
$target = Join-Path $PSScriptRoot 'data-zaloha'
if (Test-Path (Join-Path $target '.git')) {
    git -C $target pull --ff-only
} else {
    git clone https://github.com/Ladirp/CNG_station-data.git $target
}
if ($LASTEXITCODE -ne 0) {
    Write-Host 'Zálohu se nepodařilo stáhnout. Zkontrolujte připojení a že úložiště CNG_station-data existuje.'
    exit 1
}
Write-Host "Hotovo, data jsou ve složce $target"
