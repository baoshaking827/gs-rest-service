param([ValidateSet('Setup','Start','Run','Stop','Shell')][string]$Action='Run')
$ErrorActionPreference='Stop'
$base='D:\Database\MySQL'
$server="$base\mysql-8.4.13.1-winx64"
$bin="$server\bin"
$dir="$base\reader11"
$port=33071
Set-Location (Split-Path $PSScriptRoot)
function New-ReaderSecret([string]$name) {
  $bytes=New-Object byte[] 32
  [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
  $secret=[Convert]::ToBase64String($bytes)
  $secure=ConvertTo-SecureString -AsPlainText -Force -String $secret
  [PSCredential]::new($name,$secure) | Export-Clixml "$dir\$name.xml"
  return $secret
}
function Get-ReaderSecret([string]$name) {
  (Import-Clixml "$dir\$name.xml").GetNetworkCredential().Password
}
function Test-ReaderServer {
  if (!(Test-Path "$dir\server.pid")) {return $false}
  $proc=Get-Process -Id ([int](Get-Content "$dir\server.pid" -First 1)) -ErrorAction SilentlyContinue
  return ($proc -and $proc.Path -eq "$bin\mysqld.exe")
}
function Start-ReaderServer {
  if (Test-ReaderServer) {return}
  if ([Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners().Port -contains $port){throw 'Port 33071 is busy.'}
  $options=@("--defaults-file=$dir\my.ini")
  if(Test-Path "$dir\first.sql"){$options+="--init-file=$dir\first.sql"}
  Start-Process "$bin\mysqld.exe" -ArgumentList $options -WorkingDirectory $dir -WindowStyle Hidden
  for($i=0;$i -lt 120;$i++){
    Start-Sleep -Milliseconds 250
    if((Test-ReaderServer) -and ([Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners().Port -contains $port)){return}
  }
  throw "See $dir\server.err"
}
function Invoke-ReaderClient([string]$name,[string]$mode) {
  $file="$dir\$([guid]::NewGuid()).cnf"
  try {
    "[client]","host=127.0.0.1","port=$port","user=$name","password=$(Get-ReaderSecret $name)","ssl-mode=REQUIRED" | Set-Content $file -Encoding Ascii
    if ($mode -eq 'Stop') { & "$bin\mysqladmin.exe" "--defaults-file=$file" shutdown }
    elseif ($mode -eq 'Setup') { Get-Content src/main/resources/schema.sql -Raw | & "$bin\mysql.exe" "--defaults-file=$file" reader_v11 }
    else { & "$bin\mysql.exe" "--defaults-file=$file" --default-character-set=utf8mb4 reader_v11 }
    if($LASTEXITCODE){throw 'MySQL client failed.'}
  } finally {Remove-Item -LiteralPath $file -ErrorAction SilentlyContinue}
}
if ($Action -eq 'Setup'){
  if(Test-Path $dir){throw "Already exists: $dir. No changes made."}
  if(!(Test-Path "$bin\mysqld.exe")){throw "Extract MySQL Community 8.4.13.1 ZIP to $base first."}
  New-Item -ItemType Directory $dir|Out-Null
  $sid=[Security.Principal.WindowsIdentity]::GetCurrent().User.Value
  icacls.exe $dir /inheritance:r /grant:r ("*"+$sid+":(OI)(CI)F") "*S-1-5-18:(OI)(CI)F" "*S-1-5-32-544:(OI)(CI)F" |Out-Null
  if($LASTEXITCODE){throw 'Cannot protect database files.'}
  New-Item -ItemType Directory "$dir\tmp"|Out-Null
  $d=$dir.Replace('\','/')
  @"
[mysqld]
basedir=$($server.Replace('\','/'))
datadir=$d/data
tmpdir=$d/tmp
pid-file=$d/server.pid
log-error=$d/server.err
bind-address=127.0.0.1
port=$port
mysqlx=OFF
secure-file-priv=NULL
skip-log-bin
"@ |Set-Content "$dir\my.ini" -Encoding Ascii
  & "$bin\mysqld.exe" "--defaults-file=$dir\my.ini" --initialize
  if($LASTEXITCODE){throw "Initialization failed: $dir\server.err"}
  $admin=New-ReaderSecret root
  $user=New-ReaderSecret reader_app
  try {
    @"
ALTER USER 'root'@'localhost' IDENTIFIED BY '$admin';
CREATE DATABASE reader_v11 CHARACTER SET utf8mb4;
CREATE USER 'reader_app'@'127.0.0.1' IDENTIFIED BY '$user';
GRANT SELECT,INSERT,UPDATE,DELETE ON reader_v11.* TO 'reader_app'@'127.0.0.1';
"@ |Set-Content "$dir\first.sql" -Encoding Ascii
    Start-ReaderServer
  } finally {Remove-Item -LiteralPath "$dir\first.sql" -ErrorAction SilentlyContinue}
  Invoke-ReaderClient root Setup
  Write-Host 'MySQL ready on 127.0.0.1:33071'
  return
}
if (!(Test-Path "$dir\reader_app.xml")){throw 'Initialize the dedicated instance first. See README.md.'}
if($Action -eq 'Stop'){
  if(Test-ReaderServer){Invoke-ReaderClient root Stop}
  return
}
Start-ReaderServer
if($Action -eq 'Shell'){Invoke-ReaderClient reader_app Shell}
if($Action -eq 'Run'){
  $env:CHAT_MYSQL_URL="jdbc:mysql://127.0.0.1:$port/reader_v11?sslMode=REQUIRED"
  $env:CHAT_MYSQL_USER='reader_app'
  $env:CHAT_MYSQL_PASSWORD=Get-ReaderSecret reader_app
  $env:SPRING_SQL_INIT_MODE='never'
  Write-Host 'Open http://127.0.0.1:18087/ after startup. Stop Java with Ctrl+C, then use stop-mysql.cmd.'
  & .\mvn-d.cmd spring-boot:run "-Dspring-boot.run.profiles=mysql,local"
  exit $LASTEXITCODE
}
