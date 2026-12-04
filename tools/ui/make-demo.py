"""Made-up sessions for screenshots: ~/tas-demo/home with transcripts, projects and the plugin's saved state,
plus a stand-in claude.exe in home/bin that only answers `claude agents --json` (a few sessions running or waiting).

run-sandbox.sh --demo runs it and points the sandbox at that home, so no real conversation is shown.
Opening a session does not work there: there is no real Claude behind it.
"""
import json, os, shutil, subprocess, sys, time, uuid

# outside any git checkout, or the IDE shows that checkout's branch (the projects get a bare .git/HEAD: main)
root = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.expanduser("~"), "tas-demo"))
home = os.path.join(root, "home")
shutil.rmtree(root, ignore_errors=True)
src = os.path.join(home, "src")
now = time.time()
M, H, D = 60, 3600, 86400


def project(name):
    d = os.path.join(src, name)
    os.makedirs(os.path.join(d, ".git"), exist_ok=True)
    with open(os.path.join(d, ".git", "HEAD"), "w") as f:
        f.write("ref: refs/heads/main\n")
    return d


store = project("storefront")
api = project("payments-api")
docs = project("docs-site")

# (title, cwd, age in seconds)
sessions = [
    ("Add dark mode to the settings page", store, 1 * M),
    ("Fix flaky checkout test", store, 4 * M),
    ("Investigate slow product search", store, 3 * H),
    ("Refactor price formatting", store, 5 * H),
    ("Bump frontend dependencies", store, 1 * D),
    ("Explain the caching layer", store, 2 * D),
    ("Cart badge does not update", store, 3 * D),
    ("Write release notes for 2.4", store, 40 * M),
    ("Migrate login to OAuth 2.1", store, 6 * M),
    ("Review PR #142: cart totals", store, 6 * H),
    ("Review PR #139: image lazy loading", store, 1 * D),
    ("Add retry to the payment webhook", api, 3 * M),
    ("Idempotency keys for refunds", api, 2 * D),
    ("Update the /orders API docs", docs, 8 * H),
    ("Old spike: GraphQL gateway", store, 9 * D),
]
ids = {}
for title, cwd, age in sessions:
    sid = str(uuid.uuid5(uuid.NAMESPACE_URL, "tas-demo/" + title))
    ids[title] = sid
    d = os.path.join(home, ".claude", "projects", cwd.replace(":", "-").replace("\\", "-").replace("/", "-"))
    os.makedirs(d, exist_ok=True)
    p = os.path.join(d, sid + ".jsonl")
    lines = [
        {"type": "user", "cwd": cwd, "sessionId": sid, "message": {"role": "user", "content": title}},
        {"type": "ai-title", "aiTitle": title, "sessionId": sid},
    ]
    with open(p, "w", encoding="utf-8") as f:
        f.write("".join(json.dumps(l, separators=(",", ":")) + "\n" for l in lines))
    os.utime(p, (now - age, now - age))

folders = [("rel", "Release 2.4", ""), ("rev", "Reviews", "rel")]
folder_of = {
    "Write release notes for 2.4": "rel",
    "Migrate login to OAuth 2.1": "rel",
    "Review PR #142: cart totals": "rev",
    "Review PR #139: image lazy loading": "rev",
}
archived = ["Old spike: GraphQL gateway"]
# live background sessions, as `claude agents --json --all` reports them: working = spinner, blocked = waiting for you
live = {
    "Add dark mode to the settings page": "working",
    "Migrate login to OAuth 2.1": "working",
    "Fix flaky checkout test": "blocked",
    "Add retry to the payment webhook": "blocked",
}
cwd_of = {t: c for t, c, _ in sessions}
agents = [{"kind": "background", "id": ids[t][:8], "sessionId": ids[t], "name": t, "cwd": cwd_of[t], "state": st,
           "status": "busy" if st == "working" else "waiting", "pid": 4000 + i, "startedAt": int(now * 1000)}
          for i, (t, st) in enumerate(live.items())]
bin_dir = os.path.join(home, "bin")
os.makedirs(bin_dir)
with open(os.path.join(bin_dir, "agents.json"), "w", encoding="utf-8") as f:
    json.dump(agents, f)
fake = r"""
using System; using System.IO; using System.Threading;
public static class Program {
    public static int Main(string[] args) {
        Console.OutputEncoding = new System.Text.UTF8Encoding(false);
        if (args.Length > 0 && args[0] == "agents") {
            Console.Write(File.ReadAllText(Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "agents.json")));
            return 0;
        }
        if (args.Length > 0 && (args[0] == "stop" || args[0] == "rm")) return 0;
        Console.WriteLine("Demo session: no Claude here.");
        Thread.Sleep(Timeout.Infinite);
        return 0;
    }
}
"""
cs = os.path.join(bin_dir, "claude.cs")
with open(cs, "w", encoding="utf-8") as f:
    f.write(fake)
exe = os.path.join(bin_dir, "claude.exe")
subprocess.run(["powershell", "-NoProfile", "-Command",
                f"Add-Type -Path '{cs}' -OutputType ConsoleApplication -OutputAssembly '{exe}'"], check=True)


def x(s):
    return s.replace("&", "&amp;").replace('"', "&quot;").replace("<", "&lt;")


xml = ['<?xml version="1.0" encoding="UTF-8"?>', '<project version="4">', '  <component name="ClaudeSessions">',
       '    <option name="attach" value="true" />', '    <option name="folders">', "      <list>"]
for fid, name, parent in folders:
    xml += ["        <FolderEntry>", f'          <option name="id" value="{fid}" />',
            f'          <option name="name" value="{x(name)}" />',
            f'          <option name="parentId" value="{parent}" />', "        </FolderEntry>"]
xml += ["      </list>", "    </option>", '    <option name="folderOf">', "      <map>"]
xml += [f'        <entry key="{ids[t]}" value="{f}" />' for t, f in folder_of.items()]
xml += ["      </map>", "    </option>", '    <option name="archived">', "      <list>"]
xml += [f'        <option value="{ids[t]}" />' for t in archived]
xml += ["      </list>", "    </option>", "  </component>", "</project>", ""]
os.makedirs(os.path.join(store, ".idea"), exist_ok=True)
with open(os.path.join(store, ".idea", "workspace.xml"), "w", encoding="utf-8") as f:
    f.write("\n".join(xml))
print(store)
