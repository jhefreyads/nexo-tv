$path = 'C:\Program Files\Apollo\config\sunshine_state.json'
$backup = "$path.before-equip-permission.json"
Copy-Item -LiteralPath $path -Destination $backup -Force
$state = Get-Content -LiteralPath $path -Raw | ConvertFrom-Json
$device = $state.root.named_devices | Where-Object { $_.name -eq 'equip' }
if (-not $device) { throw 'Dispositivo equip não encontrado.' }
$device.name = 'equip 2581'
$device.perm = 119480064
$state | ConvertTo-Json -Depth 20 | Set-Content -LiteralPath $path -Encoding UTF8
Restart-Service -Name ApolloService -Force
Get-Service -Name ApolloService | Select-Object Name, Status, StartType
