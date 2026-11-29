$ErrorActionPreference = 'Stop'
# The per-user .msi from the release, checked against its SHA-256 before it runs.
$packageArgs = @{
  packageName    = 'fluidmessages-web'
  fileType       = 'msi'
  url64bit       = 'https://github.com/Lin8x/FluidMessages/releases/download/v@VERSION@/FluidMessages-Web-@VERSION@-Windows.msi'
  checksum64     = '@SHA256@'
  checksumType64 = 'sha256'
  silentArgs     = '/qn /norestart'
  validExitCodes = @(0, 3010, 1641)
}
Install-ChocolateyPackage @packageArgs
