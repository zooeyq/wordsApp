param([string]$ImagePath,[string]$OutputPath,[switch]$Languages)
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Runtime.WindowsRuntime
Add-Type -AssemblyName System.Drawing
$null=[Windows.Storage.StorageFile,Windows.Storage,ContentType=WindowsRuntime]
$null=[Windows.Graphics.Imaging.BitmapDecoder,Windows.Graphics.Imaging,ContentType=WindowsRuntime]
$null=[Windows.Media.Ocr.OcrEngine,Windows.Foundation,ContentType=WindowsRuntime]
$asTask=[System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {$_.Name -eq 'AsTask' -and $_.IsGenericMethod -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'} | Select-Object -First 1
function Await($op,$type){$task=$asTask.MakeGenericMethod($type).Invoke($null,@($op));$task.Wait();$task.Result}

$engine=$null
$en=[Windows.Globalization.Language,Windows.Globalization,ContentType=WindowsRuntime]::new('en-US')
$engine=[Windows.Media.Ocr.OcrEngine]::TryCreateFromLanguage($en)
if(!$engine){$engine=[Windows.Media.Ocr.OcrEngine]::TryCreateFromUserProfileLanguages()}
if($Languages){
  if($engine){"engine=$($engine.RecognizerLanguage.LanguageTag)"}else{"engine=none"}
  [Windows.Media.Ocr.OcrEngine]::AvailableRecognizerLanguages | ForEach-Object {"language=$($_.LanguageTag)"}
  exit 0
}
if(!$engine){throw 'Windows OCR engine unavailable'}

# The engine likes a page around 2400px on its long edge: phone photos are often
# smaller than that (text too small to read) or much larger (wasted work).
# The EXIF orientation tag is lost when the bitmap is rewritten as PNG, so the
# rotation has to be baked into the pixels here.
function Prepare([string]$src,[string]$dest,[int]$longEdge){
  $img=[System.Drawing.Image]::FromFile($src)
  try{
    $angle=0
    if($img.PropertyIdList -contains 0x0112){
      switch($img.GetPropertyItem(0x0112).Value[0]){3{$angle=180}6{$angle=90}8{$angle=270}}
    }
    $sw=[float]$img.Width;$sh=[float]$img.Height
    if($angle -eq 90 -or $angle -eq 270){$dw=$sh;$dh=$sw}else{$dw=$sw;$dh=$sh}
    $long=[Math]::Max($dw,$dh)
    $scale=[Math]::Min(3.0,[Math]::Max(0.5,$longEdge/$long))
    $nw=[Math]::Max(1,[int][Math]::Round($dw*$scale));$nh=[Math]::Max(1,[int][Math]::Round($dh*$scale))
    $bmp=[System.Drawing.Bitmap]::new($nw,$nh)
    $g=[System.Drawing.Graphics]::FromImage($bmp)
    $g.InterpolationMode=[System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.PixelOffsetMode=[System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $g.Clear([System.Drawing.Color]::White)
    $g.TranslateTransform($nw/2.0,$nh/2.0)
    if($angle -ne 0){$g.RotateTransform($angle)}
    $g.DrawImage($img,-$sw*$scale/2.0,-$sh*$scale/2.0,$sw*$scale,$sh*$scale)
    $g.Dispose()
    $bmp.Save($dest,[System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
  } finally {$img.Dispose()}
}

function Read-Text([string]$path){
  $file=Await ([Windows.Storage.StorageFile]::GetFileFromPathAsync($path)) ([Windows.Storage.StorageFile])
  $stream=Await ($file.OpenAsync([Windows.Storage.FileAccessMode]::Read)) ([Windows.Storage.Streams.IRandomAccessStream])
  $decoder=Await ([Windows.Graphics.Imaging.BitmapDecoder]::CreateAsync($stream)) ([Windows.Graphics.Imaging.BitmapDecoder])
  $bitmap=Await ($decoder.GetSoftwareBitmapAsync()) ([Windows.Graphics.Imaging.SoftwareBitmap])
  $result=Await ($engine.RecognizeAsync($bitmap)) ([Windows.Media.Ocr.OcrResult])
  $stream.Dispose()
  ($result.Lines.Text -join "`n")
}
function Score([string]$text){ return @($text -split "`n" | Where-Object {$_ -match '[A-Za-z]'}).Count }

$dir=Split-Path -Parent $OutputPath
$temp=@()
try{
  $best=''
  foreach($edge in 2400,3200){
    $prep=Join-Path $dir ("ocr-{0}.png" -f $edge)
    try{
      Prepare $ImagePath $prep $edge
      $temp+=$prep
      $text=Read-Text $prep
    }catch{
      # formats System.Drawing cannot decode (HEIC and friends) go straight to the engine
      $text=Read-Text $ImagePath
    }
    if((Score $text) -gt (Score $best)){$best=$text}
    if((Score $best) -ge 5){break}
  }
  if((Score $best) -eq 0){$best=Read-Text $ImagePath}
  [IO.File]::WriteAllText($OutputPath,$best,[Text.UTF8Encoding]::new($false))
} finally {
  foreach($f in $temp){try{Remove-Item -LiteralPath $f -Force -ErrorAction SilentlyContinue}catch{}}
}
