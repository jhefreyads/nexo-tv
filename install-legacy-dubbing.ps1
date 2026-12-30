$legacy = 'F:\Games\Rockstar Games\Grand Theft Auto V Legacy'
$src = 'C:\Users\Jhefrey\Downloads\gta_dublagem_extract_legacy\Arquivos'
$stamp = Get-Date -Format 'yyyyMMdd_HHmmss'
$backup = Join-Path $legacy "_backup_dublagem_$stamp"
New-Item -ItemType Directory -Path $backup -Force | Out-Null
Get-ChildItem -LiteralPath $src -Recurse -File | ForEach-Object {
  $rel = $_.FullName.Substring($src.Length).TrimStart('\')
  $dst = Join-Path $legacy $rel
  if (Test-Path -LiteralPath $dst) {
    $bd = Join-Path $backup $rel
    New-Item -ItemType Directory -Path (Split-Path $bd) -Force | Out-Null
    Copy-Item -LiteralPath $dst -Destination $bd -Force
  }
  New-Item -ItemType Directory -Path (Split-Path $dst) -Force | Out-Null
  Copy-Item -LiteralPath $_.FullName -Destination $dst -Force
}
Write-Output "Dublagem instalada. Backup: $backup"
