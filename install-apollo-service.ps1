Stop-Process -Name sunshine -Force -ErrorAction SilentlyContinue
sc.exe stop ApolloService | Out-Null
sc.exe delete ApolloService | Out-Null
Start-Sleep -Seconds 1
$bin = '"C:\Program Files\Apollo\tools\sunshinesvc.exe"'
sc.exe create ApolloService binPath= $bin start= auto DisplayName= 'Apollo Game Streaming Service' | Out-Null
sc.exe description ApolloService 'Apollo game streaming host service' | Out-Null
sc.exe start ApolloService | Out-Null
