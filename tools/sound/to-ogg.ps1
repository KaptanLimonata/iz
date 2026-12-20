# Converts the generated WAV sounds to OGG Vorbis, the format that goes into the app.
# Same input gives the same bytes: metadata dropped, bit-exact flags, fixed Ogg stream serial.
# Usage (from the repository root):
#   powershell -File tools/sound/to-ogg.ps1 [-In design/iz2/constellation/sounds] [-Out design/iz2/handoff/sounds]
# Needs ffmpeg with libvorbis on PATH (here: ffmpeg 8.1.2, Gyan full build via winget).
param(
  [string]$In = "design/iz2/constellation/sounds",
  [string]$Out = "design/iz2/handoff/sounds",
  [int]$Quality = 5   # libvorbis -q:a 5, about 160 kbit/s stereo; transparent for these short sounds
)
$ErrorActionPreference = "Stop"
New-Item -ItemType Directory -Force $Out | Out-Null
$total = 0
Get-ChildItem $In -Filter *.wav | Sort-Object Name | ForEach-Object {
  $dst = Join-Path $Out ($_.BaseName + ".ogg")
  & ffmpeg -hide_banner -loglevel error -y -i $_.FullName -map_metadata -1 -fflags +bitexact -flags:a +bitexact -c:a libvorbis -q:a $Quality -serial_offset 1 $dst
  if ($LASTEXITCODE -ne 0) { throw "ffmpeg failed on $($_.Name)" }
  $size = (Get-Item $dst).Length
  $total += $size
  "{0,-12} {1,9} B  (wav {2,9} B)" -f ($_.BaseName + ".ogg"), $size, $_.Length
}
"total        {0,9} B" -f $total
