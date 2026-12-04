# input.ps1 -ProcId <pid> [-Click "x,y"] [-Move "x,y"] [-Keys "<SendKeys>"] [-Double] [-Right]   (window-relative, physical px)
param([int]$ProcId, [string]$Click = "", [string]$Keys = "", [string]$Move = "", [switch]$Double, [switch]$Right)
Add-Type @"
using System;
using System.Runtime.InteropServices;
public class I2 {
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [DllImport("user32.dll")] public static extern bool SetProcessDpiAwarenessContext(IntPtr c);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
  [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr h, int c);
  [DllImport("user32.dll")] public static extern void keybd_event(byte k, byte s, uint f, IntPtr e);
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
  [DllImport("user32.dll")] public static extern IntPtr LoadKeyboardLayout(string id, uint f);
  [DllImport("user32.dll")] public static extern bool PostMessage(IntPtr h, uint m, IntPtr w, IntPtr l);
  [DllImport("user32.dll")] public static extern void mouse_event(uint f, uint x, uint y, uint d, IntPtr e);
  public struct RECT { public int L, T, R, B; }
}
"@
# per-monitor aware: window and cursor positions in physical pixels on every monitor, whatever its scale
if (-not [I2]::SetProcessDpiAwarenessContext([IntPtr](-4))) { [I2]::SetProcessDPIAware() | Out-Null }
$p = Get-Process -Id $ProcId
$h = $p.MainWindowHandle
# Windows lets a background process take the foreground only right after a key event: tap Alt first.
for ($try = 0; $try -lt 3 -and [I2]::GetForegroundWindow() -ne $h; $try++) {
  [I2]::keybd_event(0x12, 0, 0, [IntPtr]::Zero); [I2]::keybd_event(0x12, 0, 2, [IntPtr]::Zero)
  [I2]::ShowWindow($h, 9) | Out-Null
  [I2]::SetForegroundWindow($h) | Out-Null
  Start-Sleep -Milliseconds 300
}
# never click or type into whatever other window is on top
if ([I2]::GetForegroundWindow() -ne $h) { "not in front: nothing sent [$($p.MainWindowTitle)]"; exit 1 }
$r = New-Object I2+RECT; [I2]::GetWindowRect($h, [ref]$r) | Out-Null
if ($Move) { $xy = $Move.Split(','); [I2]::SetCursorPos($r.L + [int]$xy[0], $r.T + [int]$xy[1]) | Out-Null }
if ($Click) {
  $xy = $Click.Split(','); [I2]::SetCursorPos($r.L + [int]$xy[0], $r.T + [int]$xy[1]) | Out-Null
  Start-Sleep -Milliseconds 150
  $n = if ($Double) { 2 } else { 1 }
  $dn, $up = if ($Right) { 8, 16 } else { 2, 4 }
  for ($i = 0; $i -lt $n; $i++) { [I2]::mouse_event($dn, 0, 0, 0, [IntPtr]::Zero); [I2]::mouse_event($up, 0, 0, 0, [IntPtr]::Zero); Start-Sleep -Milliseconds 60 }
}
if ($Keys) {
  # SendKeys maps characters through the keyboard layout: use English here and in the window (Windows may switch back)
  $kl = [I2]::LoadKeyboardLayout("00000409", 1)
  [I2]::PostMessage($h, 0x50, [IntPtr]::Zero, $kl) | Out-Null
  Start-Sleep -Milliseconds 200
  (New-Object -ComObject WScript.Shell).SendKeys($Keys)
}
"ok [$($p.MainWindowTitle)]"
