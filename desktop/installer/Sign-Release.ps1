# Run on the release workstation with a publisher certificate in CurrentUser\My.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Installer,
    [Parameter(Mandatory)][ValidatePattern('^[a-fA-F0-9]{40}$')][string]$Thumbprint
)
$ErrorActionPreference = 'Stop'
$path = (Resolve-Path -LiteralPath $Installer).ProviderPath
if ([IO.Path]::GetFileName($path) -notmatch '^NearDrop-\d+\.\d+\.\d+-Windows-x64-Setup\.exe$') {
    throw 'Expected a versioned NearDrop installer'
}
$cert = Get-Item -LiteralPath "Cert:\CurrentUser\My\$Thumbprint"
if (!$cert.HasPrivateKey -or $cert.NotAfter -le (Get-Date) -or $cert.NotBefore -gt (Get-Date)) {
    throw 'The publisher certificate is unavailable or outside its validity period'
}
if ((Get-AuthenticodeSignature -LiteralPath $path).Status -ne 'NotSigned') {
    throw 'Only an unsigned installer may be signed'
}
$tool = (Get-Command signtool.exe -CommandType Application).Source
& $tool sign /sha1 $Thumbprint /fd SHA256 /tr https://timestamp.digicert.com /td SHA256 $path
if ($LASTEXITCODE -ne 0) { throw 'Signing failed' }
& $tool verify /pa /all /tw $path
if ($LASTEXITCODE -ne 0) { throw 'Signature verification failed' }
$signature = Get-AuthenticodeSignature -LiteralPath $path
if ($signature.Status -ne 'Valid' -or $signature.SignerCertificate.Thumbprint -ne $Thumbprint -or !$signature.TimeStamperCertificate) {
    throw 'Missing trusted timestamp or unexpected publisher'
}
Get-FileHash -Algorithm SHA256 -LiteralPath $path
