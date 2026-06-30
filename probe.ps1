param([ValidateSet('evidence','target')][string]$Capture='evidence')
$ErrorActionPreference='Stop'
$run=[guid]::NewGuid().ToString('N')
$env:BOOK_PROBE=$run
$id=[guid]::NewGuid().ToString()
foreach($round in 1,2){
 $env:BOOK_PROBE_STOP=[guid]::NewGuid().ToString("N")
 $start=Get-Date
 $log="evidence\$run-$round.log"
 $psi=New-Object System.Diagnostics.ProcessStartInfo
 $psi.FileName=$env:ComSpec
 $psi.Arguments="/d /c run.bat > $log 2>&1"
 $psi.WorkingDirectory=$pwd.Path
 $psi.UseShellExecute=$false
 $psi.CreateNoWindow=$true
 $proc=[Diagnostics.Process]::Start($psi)
 try {
  $url=$null
  for($i=0;$i -lt 120;$i++){
   if($proc.HasExited){throw 'Startup failed'}
   $line=Get-Content $log -First 1 -ErrorAction SilentlyContinue
   if($line -match 'http://127\.0\.0\.1:\d+'){$url=$Matches[0];break}
   Start-Sleep -Milliseconds 250
  }
  if(!$url){throw 'Timed out'}
  if($round -eq 1){
   foreach($i in 1..8){
    foreach($order in @("$i 1 LIMIT BUY $(10000-$i) $($i*6+13) 0","$(10+$i) 2 LIMIT SELL $(10000+$i) $(62-5*$i) 0")){
     Invoke-RestMethod "$url/order" -Method Post -Headers @{'X-Book'='local'} -Body $order -ContentType text/plain
    }
   }
   Invoke-RestMethod "$url/order" -Method Post -Headers @{'X-Book'='local'} -Body '19 3 MARKET BUY 0 7 0' -ContentType text/plain
  }
  $state=Invoke-RestMethod "$url/depth"
  if($state.last -ne 10001 -or $state.asks[0][1] -ne 50 -or $state.bids.Count -ne 8){throw 'Incorrect depth'}
  Write-Output "Round $round depth verified"
  if($round -eq 2){
   foreach($mode in 'light','dark'){
    $edge='C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe'
    $argsList="--headless --disable-gpu --disable-background-networking --no-first-run --user-data-dir=""$pwd\.runtime\$run-$mode"" --window-size=1400,950 --virtual-time-budget=3000 --screenshot=""$pwd\$Capture\$mode.png"" $url/#$mode"
    $browser=Start-Process -FilePath $edge -WindowStyle Hidden -ArgumentList $argsList -PassThru
    if(!$browser.WaitForExit(30000) -or !(Test-Path "$Capture/$mode.png")){throw 'Capture failed'}
   }
  }
 } finally {
  New-Item -ItemType File ".runtime/$env:BOOK_PROBE_STOP.stop" | Out-Null
  if(!$proc.WaitForExit(30000)){throw 'Shutdown timeout'}
  Write-Output "Launcher exit $($proc.ExitCode) in $(((Get-Date)-$start).TotalSeconds)s $log"
  if($proc.ExitCode -ne 0){throw 'Launcher failed'}
 }
}
$output='depth' | & .\run.bat cli
if($LASTEXITCODE -or ($output|ConvertFrom-Json).last -ne 10001){throw 'CLI replay failed'}
Write-Output "CLI replay passed"
