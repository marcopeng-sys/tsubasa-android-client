param(
 [Parameter(Mandatory=$true)][string]$VendorDir,
 [Parameter(Mandatory=$true)][string]$OutDir,
 [switch]$TestBuild
)
$ErrorActionPreference='Stop'
$vendor=(Resolve-Path $VendorDir).Path
$expected=@{
 'yamabiko.exe'='94740a667ac04a3bde958191ebd6a147db132a3c62dd0541416e5438bc76971a'
 'wintun.dll'='e5da8447dc2c320edc0fc52fa01885c103de8c118481f683643cacc3220dafce'
 'YamlDotNet.dll'='4adb2cb562a3c418c584d1203d29a1431398ce454aa92fb6272545d6acb792cb'
}
foreach($n in $expected.Keys){
 $file=Join-Path $vendor $n
 if((Get-FileHash -Algorithm SHA256 $file).Hash.ToLowerInvariant() -ne $expected[$n]){throw "Dependency digest mismatch: $n"}
}
$sig=Get-AuthenticodeSignature (Join-Path $vendor 'wintun.dll')
if($sig.Status -ne 'Valid' -or $sig.SignerCertificate.Subject -notlike '*WireGuard*'){throw 'Wintun publisher verification failed'}
if(Test-Path $OutDir){throw 'Output folder already exists; choose a fresh folder'}
New-Item -ItemType Directory -Path $OutDir | Out-Null
$out=(Resolve-Path $OutDir).Path
foreach($n in $expected.Keys){Copy-Item (Join-Path $vendor $n) (Join-Path $out $n)}
$src=(Resolve-Path (Join-Path $PSScriptRoot 'TsubasaWindowsClient.cs')).Path
$compiler="$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
$exe=Join-Path $out 'Tsubasa-Windows.exe'
$yaml=Join-Path $out 'YamlDotNet.dll'
$opts=@('/nologo','/platform:x64','/target:winexe','/optimize+','/codepage:65001','/utf8output',"/out:$exe","/reference:$yaml",'/reference:System.Windows.Forms.dll','/reference:System.Drawing.dll','/reference:System.Security.dll','/reference:System.Web.Extensions.dll')
if($TestBuild){$opts+= '/define:TSUBASA_TEST'}
& $compiler @opts $src
if($LASTEXITCODE -ne 0 -or !(Test-Path $exe)){throw 'Native client compile failed'}
# Original notices accompany both variants.
foreach($n in @('LICENSE','NOTICE','THIRD-PARTY-LICENSES.txt','YamlDotNet-LICENSE.txt','CHANGELOG.md','THREAT-MODEL.md')){
 $license=Join-Path $vendor $n;if(!(Test-Path $license)){throw "Missing dependency notice: $n"};Copy-Item $license (Join-Path $out $n)
}
(Get-FileHash -Algorithm SHA256 $src).Hash.ToLowerInvariant()+"  TsubasaWindowsClient.cs" | Out-File -Encoding ascii (Join-Path $out 'SOURCE-SHA256.txt')
Get-FileHash -Algorithm SHA256 $exe
