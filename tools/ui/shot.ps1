# Screenshot of the sandbox IDE window. Usage: shot.ps1 -Out <png> -ProcId <pid> [-Crop "x,y,w,h"]
param([string]$Out, [int]$ProcId, [string]$Crop = "")
Add-Type -AssemblyName System.Drawing
Add-Type @"
using System;
using System.Runtime.InteropServices;
public class W2 {
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [DllImport("user32.dll")] public static extern bool SetProcessDpiAwarenessContext(IntPtr c);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr h, IntPtr dc, uint f);
  public struct RECT { public int L, T, R, B; }
}
"@
if (-not [W2]::SetProcessDpiAwarenessContext([IntPtr](-4))) { [W2]::SetProcessDPIAware() | Out-Null }
$p = Get-Process -Id $ProcId
$h = $p.MainWindowHandle
$r = New-Object W2+RECT
[W2]::GetWindowRect($h, [ref]$r) | Out-Null
$w = $r.R - $r.L; $hh = $r.B - $r.T
$bmp = New-Object System.Drawing.Bitmap $w, $hh
$g = [System.Drawing.Graphics]::FromImage($bmp)
$dc = $g.GetHdc()
[W2]::PrintWindow($h, $dc, 2) | Out-Null
$g.ReleaseHdc($dc)
if ($Crop) {
  $c = $Crop.Split(',') | ForEach-Object { [int]$_ }
  $bmp = $bmp.Clone((New-Object System.Drawing.Rectangle $c[0], $c[1], $c[2], $c[3]), $bmp.PixelFormat)
}
$bmp.Save($Out, [System.Drawing.Imaging.ImageFormat]::Png)
"saved {0}x{1} [{2}]" -f $w, $hh, $p.MainWindowTitle
