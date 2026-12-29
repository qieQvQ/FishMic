#!/usr/bin/env python3
"""One-way FishMic mirror. No force pushes, branch deletion or credential logging."""

import hashlib
import json
import os
import re
import secrets
import subprocess
import sys
import time
import traceback
import urllib.error
import urllib.request

GITHUB = "https://api.github.com/repos/qieQvQ/FishMic"
GITEE = "https://gitee.com/api/v5"
UPSTREAM = "https://github.com/qieQvQ/FishMic"
ORIGINAL = "04dd901f3fa6d84da97b7d2f87c8246a7c1be0b3"
DESCRIPTION = "FishMic · Android 手机无线麦克风与 Windows 接收端 · GitHub 官方镜像"
MAX_BYTES = 100_000_000
TOKEN = os.environ.get("GITEE_TOKEN", "").strip()
GH_TOKEN = os.environ.get("GH_TOKEN", "").strip()
OWNER = os.environ.get("GITEE_OWNER", "").strip()


class MirrorError(Exception):
    pass


class NoRedirect(urllib.request.HTTPRedirectHandler):
    """Never forward authentication headers to redirected URLs."""
    def redirect_request(self, *args, **kwargs):
        return None


def check(condition, message):
    if not condition:
        raise MirrorError(message)


def safe_identity(text, *, account=False, field="commit or release"):
    """Fail closed before publishing a numeric handle or QQ contact information."""
    suspect = re.search(r"(?i)@(?:[a-z0-9.-]+\.)?qq\.com|(?:qq|企鹅号)\s*[:：号-]?\s*\d{5,}", text)
    if account:
        text = re.sub(r"\d+\+[\w-]+@users\.noreply\.github\.com", "", text, flags=re.I)
        suspect = suspect or re.search(r"\d{5,}", text)
    check(not suspect, f"Privacy check failed. Review {field}.")


def check_profile(user, public):
    """Only report the offending field names, never their values."""
    login = user["login"]
    check(public.get("login") == login, "Unexpected public profile.")
    fields = {"display name": user.get("name"), "public name": public.get("name"),
              "public email": public.get("email"), "public bio": public.get("bio")}
    # Only the explicitly approved handle can contain a sequence of digits.
    if OWNER.lower() != login.lower():
        fields["account handle"] = login
    blocked = []
    for label, value in fields.items():
        try:
            safe_identity(str(value or ""), account=label != "public bio")
        except MirrorError:
            blocked.append(label)
    check(not blocked, "Privacy check failed. Review Gitee " + ", ".join(blocked) + ".")


def request(url, *, method="GET", data=None, headers=None, allow=(), operation="request"):
    client = urllib.request.build_opener(NoRedirect)
    req = urllib.request.Request(url, data=data, headers=headers or {}, method=method)
    for attempt in range(3):
        try:
            with client.open(req, timeout=300 if method == "POST" else 90) as response:
                payload = response.read()
                return json.loads(payload) if payload else {}
        except urllib.error.HTTPError as err:
            if err.code in allow:
                return None
            if method != "GET" or err.code not in (429, 500, 502, 503, 504) or attempt == 2:
                raise MirrorError(f"{operation} failed (HTTP {err.code}).") from None
        except (OSError, ValueError):
            if method != "GET" or attempt == 2:
                raise MirrorError(f"{operation} failed (network or JSON).") from None
        time.sleep(3 * (attempt + 1))


def gitee(path, method="GET", fields=None, *, anonymous=False, allow=(), op="Gitee API"):
    headers = {} if anonymous else {"Authorization": "token " + TOKEN}
    data = None
    if fields is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(fields, ensure_ascii=False).encode()
    return request(GITEE + path, method=method, data=data, headers=headers, allow=allow, operation=op)


def git(*args, remote=False, missing=False):
    env = os.environ.copy()
    env.pop("GH_TOKEN", None)
    env.pop("GITEE_TOKEN", None)
    if remote:
        env.update(GIT_TERMINAL_PROMPT="0", MIRROR_PASSWORD=TOKEN, MIRROR_USERNAME=OWNER)
        # Scope credentials to this command and the exact vendor host.
        helper = ('!f() { if [ "$1" = get ]; then '
                  'printf "username=%s\\npassword=%s\\n" "$MIRROR_USERNAME" "$MIRROR_PASSWORD"; fi; }; f')
        args = ("-c", "credential.helper=", "-c", "credential.https://gitee.com.helper=" + helper,
                "-c", "http.followRedirects=false", "-c", "http.version=HTTP/1.1",
                "-c", "http.postBuffer=52428800", *args)
    run = subprocess.run(["git", *args], env=env, capture_output=True, text=True, timeout=360 if remote else 60)
    if missing and run.returncode:
        return None
    if run.returncode:
        # Do not emit git errors that could include server-supplied identity information.
        raise MirrorError("Git operation failed. Check Gitee write access and branch history.")
    return run.stdout.strip()


def github_releases():
    headers = {"Accept": "application/vnd.github+json"}
    if GH_TOKEN:
        headers["Authorization"] = "Bearer " + GH_TOKEN
    page = 1
    while True:
        batch = request(f"{GITHUB}/releases?per_page=100&page={page}", headers=headers, operation="GitHub releases")
        for entry in batch:
            if not entry["draft"]:
                yield entry
        if len(batch) < 100:
            break
        page += 1


def download(asset):
    # These are PUBLIC release assets. Do not send either service's token.
    url = asset["browser_download_url"]
    check(url.startswith(UPSTREAM + "/releases/download/"), "Unexpected asset origin.")
    check(0 < asset["size"] <= MAX_BYTES, "Attachment outside Gitee size limits.")
    with urllib.request.urlopen(url, timeout=180) as response:
        data = response.read(MAX_BYTES + 1)
    check(len(data) == asset["size"], "Incomplete GitHub asset.")
    digest = "sha256:" + hashlib.sha256(data).hexdigest()
    check(digest == asset.get("digest"), "GitHub asset failed SHA-256 verification.")
    return data


def upload(path, name, data):
    boundary = secrets.token_hex(24)
    start = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{name}"\r\n'
             'Content-Type: application/octet-stream\r\n\r\n').encode()
    body = start + data + f"\r\n--{boundary}--\r\n".encode()
    return request(GITEE + path, method="POST", data=body, operation="Gitee asset upload",
                   headers={"Authorization": "token " + TOKEN,
                            "Content-Type": "multipart/form-data; boundary=" + boundary})


def valid_tag(tag):
    return re.fullmatch(r"v[0-9][A-Za-z0-9.+_-]*", tag) is not None


def preflight(releases):
    check(git("rev-parse", "--verify", "HEAD"), "Missing head.")
    check(git("rev-list", "--max-parents=0", "HEAD") == ORIGINAL, "Unexpected source history.")
    safe_identity(git("log", "--format=%an %ae %cn %ce", "HEAD"), account=True)
    safe_identity(git("log", "--format=%B", "HEAD"))
    tags = {}
    for tag in git("tag", "--merged", "HEAD").splitlines():
        if not valid_tag(tag):
            continue
        safe_identity(git("for-each-ref", "--format=%(taggername) %(taggeremail)", "refs/tags/" + tag),
                      account=True)
        safe_identity(git("for-each-ref", "--format=%(contents)", "refs/tags/" + tag))
        tags[tag] = git("rev-parse", f"refs/tags/{tag}^{{commit}}")
    for rel in releases:
        if rel["tag_name"] not in tags:
            continue
        safe_identity((rel.get("name") or "") + "\n" + (rel.get("body") or ""))
        for asset in rel["assets"]:
            check(re.fullmatch(r"[a-zA-Z0-9_][a-zA-Z0-9_.+-]{0,180}", asset["name"]),
                  "Use portable release filenames.")
    return tags


def project():
    global OWNER
    user = gitee("/user", op="Gitee account")
    login = user["login"]
    check(re.fullmatch(r"[A-Za-z0-9_-]+", login), "Unsupported account name.")
    check(OWNER and OWNER.lower() == login.lower(), "Set GITEE_OWNER to the approved Gitee account.")
    public = gitee("/users/" + login, anonymous=True, op="Public profile")
    check_profile(user, public)
    OWNER = login
    path = f"/repos/{login}/fishmic"
    repo = gitee(path, allow=(404,), op="Lookup mirror")
    created = False
    if repo is None:
        # Personal repositories start private. Request visibility after the first push.
        fields = dict(name="FishMic", path="fishmic", homepage="https://myfishai.cn/",
                      auto_init=False, description=DESCRIPTION, private=True)
        repo = gitee("/user/repos", "POST", fields, op="Create personal mirror")
        created = True

    check(repo["owner"]["id"] == user["id"] and repo["path"].lower() == "fishmic",
          "Unexpected mirror ownership.")
    path = f"/repos/{login}/{repo['path']}"
    remote = f"https://gitee.com/{login}/{repo['path']}"
    print("Gitee destination:", remote, flush=True)
    return path, remote, repo, created


def sync_git(path, remote, repo, created, tags):
    destination = remote + ".git"
    refs = git("ls-remote", "--heads", "--tags", destination, remote=True)
    tips = {ref: sha for sha, ref in (line.split() for line in refs.splitlines())}
    main = tips.get("refs/heads/main")
    if tips:
        check(main and git("merge-base", "--is-ancestor", main, "HEAD", missing=True) is not None,
              "Existing Gitee repository has unrelated changes. No overwrite.")
    elif not created:
        check(repo.get("description") == DESCRIPTION, "Existing empty repo not managed by this workflow.")

    refspecs = ["HEAD:refs/heads/main"]
    for tag in tags:
        ref = "refs/tags/" + tag
        if ref in tips:
            check(tips[ref] == git("rev-parse", ref), "Conflicting Gitee version tag.")
        else:
            refspecs.append(ref + ":" + ref)
    git("push", destination, *refspecs, remote=True)
    refs = git("ls-remote", "--heads", "--tags", destination, remote=True)
    actual = {ref: sha for sha, ref in (line.split() for line in refs.splitlines())}
    check(actual.get("refs/heads/main") == git("rev-parse", "HEAD"), "Remote branch verification failed.")
    for tag in tags:
        ref = "refs/tags/" + tag
        check(actual.get(ref) == git("rev-parse", ref), "Remote tag verification failed.")
    print("Verified main and version tags.", flush=True)
    repo = gitee(path, op="Refresh Gitee repository")
    if repo.get("default_branch") != "main":
        gitee(path, "PATCH", dict(name=repo["name"], default_branch="main"), op="Set main branch")
    if repo.get("private") and repo.get("description") == DESCRIPTION:
        try:
            gitee(path, "PATCH", dict(name=repo["name"], private=False), op="Request public visibility")
        except MirrorError as err:
            print(f"::warning::{err} Continuing with release assets.", flush=True)


def assets_at(path):
    assets = {}
    page = 1
    while True:
        batch = gitee(f"{path}?per_page=100&page={page}", op="List Gitee attachments")
        for asset in batch:
            check(asset["name"] not in assets, "Duplicate Gitee attachment name.")
            assets[asset["name"]] = asset
        if len(batch) < 100:
            return assets
        page += 1


def sync_release(path, remote, rel, commit):
    tag = rel["tag_name"]
    title = rel["name"] or tag
    body = (rel["body"] or title).replace(UPSTREAM + "/releases/download/" + tag + "/",
                                        remote + "/releases/download/" + tag + "/")
    fields = dict(tag_name=tag, name=title, body=body, prerelease=bool(rel["prerelease"]))
    releases = path + "/releases"
    existing = gitee(releases + "/tags/" + tag, allow=(404,), op="Find Gitee release")
    if existing is None:
        existing = gitee(releases, "POST", dict(fields, target_commitish=commit), op="Create Gitee release")
    elif any(existing.get(k) != fields[k] for k in ("body", "name", "prerelease")):
        gitee(releases + "/" + str(existing["id"]), "PATCH", fields, op="Update Gitee release")
    files_path = f"{releases}/{int(existing['id'])}/attach_files"
    present = assets_at(files_path)
    pending = [a for a in rel["assets"] if a["state"] == "uploaded"]
    for a in pending:
        name = a["name"]
        if name in present:
            check(int(present[name]["size"]) == a["size"],
                  "Existing attachment differs in size. Publish a new tag instead of overwriting.")
            continue
        data = download(a)
        upload(files_path, name, data)
        print("Uploaded a verified attachment:", len(data), "bytes", flush=True)
    final = assets_at(files_path)
    check(all(a["name"] in final and int(final[a["name"]]["size"]) == a["size"] for a in pending),
          "Gitee attachment count/size verification failed.")
    print(f"Verified {tag}: {len(pending)} attachments", flush=True)


def main():
    if not TOKEN:
        print("::notice::Waiting for the repository secret GITEE_TOKEN.")
        return
    releases = list(github_releases())
    tags = preflight(releases)
    path, remote, repo, created = project()
    sync_git(path, remote, repo, created, tags)
    for rel in releases:
        tag = rel["tag_name"]
        if tag in tags:
            sync_release(path, remote, rel, tags[tag])
    view = gitee(path, anonymous=True, allow=(401, 403, 404), op="Public repository check")
    check(view and view.get("public") and not view.get("private"),
          "Gitee still requires public visibility approval in repository settings.")
    print("Public mirror verified:", remote, flush=True)


if __name__ == "__main__":
    try:
        main()
    except MirrorError as err:
        print("::error::" + str(err))
        sys.exit(1)
    except Exception as err:
        # Private HTTP responses, credentials and payloads must never enter a public build log.
        frames = [f for f in traceback.extract_tb(err.__traceback__) if f.filename == __file__]
        line = frames[-1].lineno if frames else "unknown"
        print(f"::error::Mirror failed at line {line} ({type(err).__name__})")
        sys.exit(1)
