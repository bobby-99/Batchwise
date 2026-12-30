$ErrorActionPreference = 'Stop'
$path = Join-Path $PSScriptRoot '../.env'
if (Test-Path $path) { throw 'Existing .env preserved' }
$generator = [Security.Cryptography.RandomNumberGenerator]::Create()
$lines = foreach ($name in 'APP_PASSWORD','AUTH_PASSWORD','MIGRATOR_PASSWORD','JWT_KEY','DEMO_PASSWORD') {
    $bytes = New-Object byte[] 32
    $generator.GetBytes($bytes)
    "$name=$([Convert]::ToBase64String($bytes))"
}
$lines | Set-Content -Encoding ascii -Path $path
$generator.Dispose()
