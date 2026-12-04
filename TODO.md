# TODO

## 0.6.3: fixes from the scenario review
- [x] Moving / reattaching a tab that runs claude itself (background off) restarts it with `claude --resume`
      (an untyped new session: with its own command) instead of running `claude attach` and failing
- [x] Startup: no auto-stop and no rewriting of the saved tabs until the tabs are restored
- [x] Background off, opening a background session that is working: ask first
      (Stop and open here / Just attach / Cancel) instead of stopping its turn
- [x] Startup: tabs are restored after the first successful `claude agents`, not before; a tab whose session
      no longer exists is skipped (no error tab, no "claude attach" of a saved conversation)
- [x] One refresh at a time: no double auto-stop, no older snapshot overwriting a newer one

## Next
- [x] 0.7.0 List layout D (as in the Claude app): folders, then the project, then other directories; no Recent /
      Waiting / Running
- [ ] Check by hand: does `claude attach` wake a stopped background session (after auto-stop)?

## Later / maybe
- [ ] Several projects open: auto-stop and "Waiting" notifications per app, not per project
- [x] Background off: sessions never show "Waiting for you" (0.7.4)
- [ ] Editor split / "Open in New Window" of a session tab starts a second process (background off)
- [ ] Classic terminal: cursor, Ctrl+V images
