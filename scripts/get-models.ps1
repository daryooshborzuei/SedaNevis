# Downloads the four model files from the official TinyASR repository (a fixed commit) and checks them.
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$dir = Join-Path $PSScriptRoot '..\models'
foreach ($line in Get-Content (Join-Path $dir 'SHA256SUMS')) {
    $sum, $name = $line -split '\s+', 2
    $file = Join-Path $dir $name
    Invoke-WebRequest "https://raw.githubusercontent.com/dkaraush/tinyasr/82df8aaa266baacd80f54f80459028dd24e55b31/models/$name" -OutFile $file
    if ((Get-FileHash $file -Algorithm SHA256).Hash -ne $sum) { throw "$name is damaged" }
    Write-Host "$name OK"
}
