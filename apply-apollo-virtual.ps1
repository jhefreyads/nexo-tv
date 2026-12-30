$appsPath = 'C:\Program Files\Apollo\config\apps.json'
$statePath = 'C:\Program Files\Apollo\config\sunshine_state.json'
$confPath = 'C:\Program Files\Apollo\config\sunshine.conf'

$apps = Get-Content -Raw $appsPath | ConvertFrom-Json
foreach ($app in $apps.apps) { $app.'virtual-display' = $true }
$apps | ConvertTo-Json -Depth 20 | Set-Content -Encoding UTF8 $appsPath

$state = Get-Content -Raw $statePath | ConvertFrom-Json
foreach ($device in $state.root.named_devices) {
    $device.always_use_virtual_display = $true
}
$state | ConvertTo-Json -Depth 20 | Set-Content -Encoding UTF8 $statePath

$conf = Get-Content -Raw $confPath
$conf = [regex]::Replace($conf, '(?m)^dd_configuration_option\s*=\s*.*$', 'dd_configuration_option = ensure_primary')
if ($conf -notmatch '(?m)^dd_configuration_option\s*=') { $conf += "`r`ndd_configuration_option = ensure_primary`r`n" }
Set-Content -Encoding UTF8 $confPath $conf

Restart-Service ApolloService -Force
Write-Host 'Apollo configurado com desktop virtual por cliente.'
