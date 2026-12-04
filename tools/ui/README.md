# UI checks in the sandbox IDE

For the **ui** criteria of `docs/user-stories.md`. Windows only (PowerShell + user32).

1. `tools/ui/run-sandbox.sh` (JAVA_HOME = the Rider JBR): a separate Rider with the plugin, on `build/ui-project`,
   background mode off. Trust the directory on first start.
2. `powershell -File tools/ui/shot.ps1 -Out shot.png -ProcId <java pid> [-Crop "x,y,w,h"]`: a screenshot of the
   sandbox window (physical pixels, works when it is covered).
3. `powershell -File tools/ui/input.ps1 -ProcId <pid> -Click "x,y" | -Move "x,y" | -Keys "<SendKeys>" [-Double] [-Right]`:
   clicks and keys, window-relative. It moves the real mouse: do not use the computer meanwhile.

4. `tools/ui/run-sandbox.sh --demo`: the same on made-up sessions (`tools/ui/make-demo.py`, in `~/tas-demo`), for
   screenshots. Crop to the tool window: the project tree shows the real home path.

Notes:
- The first click on an inactive window only activates it.
- `-Keys` switches the window (and itself) to the English layout first: SendKeys maps characters through the
  layout, and Windows may switch the window back.
- Find the pid: `Get-Process java | ? MainWindowTitle -like '*ui-project*'`.
- `input.ps1` brings the window to the front (an Alt tap lets a background process do that) and sends nothing if it
  stays behind, so a click never lands in another app. Both scripts are per-monitor DPI aware: coordinates are the
  screenshot's pixels on any monitor.
- Context menu: `-Right` (Shift+F10 is Run in the IDE keymap). A popup is its own window: `shot.ps1` does not
  capture it, copy the screen instead.
- After a pause, the first click may only give the window focus: check the screenshot and click again.
