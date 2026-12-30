$ErrorActionPreference = 'Stop'
$path = Join-Path $PSScriptRoot '../.env'
if (Test-Path $path) { throw 'Existing .env preserved' }
$generator = [Security.Cryptography.RandomNumberGenerator]::Create()
$lines = foreach ($name in 'CONSUMER_PASSWORD','PUBLISHER_PASSWORD','RABBIT_PASSWORD','APP_PASSWORD','AUTH_PASSWORD','MIGRATOR_PASSWORD','JWT_KEY','DEMO_PASSWORD') {
    $bytes = New-Object byte[] 32
    $generator.GetBytes($bytes)
    $encoded = [Convert]::ToBase64String($bytes)
    if ($name -eq 'RABBIT_PASSWORD') { $encoded = $encoded.Replace('+','-').Replace('/','_').TrimEnd('=') }
    "$name=$encoded"
}
$lines | Set-Content -Encoding ascii -Path $path
$generator.Dispose()
