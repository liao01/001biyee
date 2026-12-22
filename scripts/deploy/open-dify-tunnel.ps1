param([ValidateRange(1024,65535)][int]$LocalPort = 18080)

$ErrorActionPreference = 'Stop'
$target = 'ubuntu@42.193.184.77'
$options = @('-o','BatchMode=yes','-o','StrictHostKeyChecking=yes','-o','ConnectTimeout=8',
             '-o','ExitOnForwardFailure=yes','-i',"$env:USERPROFILE/.ssh/lyw_tencent_deploy_ed25519")
$address = & ssh.exe @options $target "sudo -n docker inspect -f '{{.NetworkSettings.Networks.dify_default.IPAddress}}' dify-nginx-1"
if ($LASTEXITCODE -ne 0 -or $address -notmatch '^172\.18\.\d{1,3}\.\d{1,3}$') {
    throw 'Cannot determine the private Dify gateway address.'
}
Write-Host "Dify: http://127.0.0.1:$LocalPort/  (Ctrl+C to close)"
& ssh.exe @options -o ServerAliveInterval=30 -N -L "127.0.0.1:${LocalPort}:${address}:18080" $target
if ($LASTEXITCODE -ne 0) { throw 'Dify SSH tunnel closed unexpectedly.' }
