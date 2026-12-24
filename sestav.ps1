# Sestaví a podepíše C:\git\zpravy\build\google-news-plus.apk přímo nástroji z Android SDK.
# Parametr -Test nejdřív spustí testy jádra, -Zive k nim přidá měření na 40 skutečných článcích.
param([switch]$Test, [switch]$Zive)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true

$sdk = 'C:\java\Android\Sdk'
$env:JAVA_HOME = 'C:\java\jdk-21.0.6+7'
$java = "$env:JAVA_HOME\bin"
$nastroje = "$sdk\build-tools\36.1.0"
$android = "$sdk\platforms\android-36\android.jar"
$verze = 9

Set-Location $PSScriptRoot
if (Test-Path build) { Remove-Item -Recurse -Force build }
New-Item -ItemType Directory build\gen, build\tridy, build\test | Out-Null

if ($Test -or $Zive) {
    & "$java\javac.exe" -encoding UTF-8 --release 17 -d build\test src\cz\googlenewsplus\Zpravy.java src\cz\googlenewsplus\Weby.java src\cz\googlenewsplus\Zajem.java src\cz\googlenewsplus\Tema.java test\ZpravyTest.java
    # certifikáty z Windows, ověřování zůstává zapnuté
    & "$java\java.exe" '-Dstdout.encoding=UTF-8' '-Djavax.net.ssl.trustStoreType=Windows-ROOT' '-Djavax.net.ssl.trustStore=NUL' `
        -cp build\test cz.googlenewsplus.ZpravyTest $(if ($Zive) { 'zive' })
}

# podpisový klíč: bez něj nejde nainstalovaná aplikace aktualizovat, jen odinstalovat a nainstalovat znovu
if (-not (Test-Path klic\klic.p12)) {
    New-Item -ItemType Directory -Force klic | Out-Null
    [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(16)) | Set-Content -NoNewline klic\heslo.txt
    & "$java\keytool.exe" -genkeypair -keystore klic\klic.p12 -storetype PKCS12 -storepass:file klic\heslo.txt `
        -alias zpravy -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=Moje zpravy'
}

& "$nastroje\aapt2.exe" compile --dir res -o build\res.zip
& "$nastroje\aapt2.exe" link -o build\zaklad.apk -I $android --manifest AndroidManifest.xml --java build\gen `
    --min-sdk-version 33 --target-sdk-version 36 --version-code $verze --version-name "1.$verze" build\res.zip
$zdroje = (Get-ChildItem src, build\gen -Recurse -Filter *.java).FullName
& "$java\javac.exe" -encoding UTF-8 -source 17 -target 17 -Xlint:-options '-XDstringConcat=inline' -cp $android -d build\tridy $zdroje
$tridy = (Get-ChildItem build\tridy -Recurse -Filter *.class).FullName
& "$nastroje\d8.bat" --release --min-api 33 --lib $android --output build $tridy
& "$java\jar.exe" --update --file build\zaklad.apk -C build classes.dex
& "$nastroje\zipalign.exe" -f 4 build\zaklad.apk build\zarovnany.apk
& "$nastroje\apksigner.bat" sign --ks klic\klic.p12 --ks-pass file:klic\heslo.txt --out build\google-news-plus.apk build\zarovnany.apk
& "$nastroje\apksigner.bat" verify build\google-news-plus.apk
Get-Item build\google-news-plus.apk | ForEach-Object { "Hotovo: $($_.FullName) ($([math]::Round($_.Length / 1KB)) kB)" }
