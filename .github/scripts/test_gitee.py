"""Offline regression checks for the mirror. Does not access either account."""
import importlib.util
from pathlib import Path
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("mirror", Path(__file__).with_name("gitee.py"))
mirror = importlib.util.module_from_spec(spec)
spec.loader.exec_module(mirror)


class MirrorTests(unittest.TestCase):
    def test_identity(self):
        for label in ("QQ: " + "1" * 8, "x" + "@" + "qq.com", "1" * 8):
            with self.assertRaises(mirror.MirrorError):
                mirror.safe_identity(label, account=True)
        mirror.safe_identity("FishAi <user@users.noreply.github.com>", account=True)

    def test_profile_privacy(self):
        private_email = "1" * 8 + "@" + "qq.com"
        user = dict(name="FishAi", login="fish", email=private_email)
        mirror.check_profile(user, {"name": "FishAi", "login": "fish"})
        with self.assertRaisesRegex(mirror.MirrorError, "public email") as error:
            mirror.check_profile(user, user)
        self.assertNotIn(private_email, str(error.exception))
        user["login"] = "alias-" + "2" * 6
        with patch.object(mirror, "OWNER", ""), self.assertRaises(mirror.MirrorError):
            mirror.check_profile(user, dict(login=user["login"]))
        with patch.object(mirror, "OWNER", user["login"]):
            mirror.check_profile(user, dict(login=user["login"]))
            with self.assertRaises(mirror.MirrorError):
                mirror.check_profile(user, user)

    def test_unrelated_destination(self):
        def foreign(*args, **kwargs):
            if args[0] == "ls-remote":
                return "abc123\trefs/heads/main"
            if args[0] == "merge-base":
                return None
            raise AssertionError("Attempted a write")
        with patch.object(mirror, "git", foreign), self.assertRaises(mirror.MirrorError):
            mirror.sync_git("", "", {}, False, {})

    def test_personal_repository(self):
        user = dict(id=10, name="FishAi", login="example")
        def api(path, method="GET", fields=None, **kwargs):
            if path in ("/user", "/users/example"):
                return user
            if path == "/repos/example/fishmic":
                return None
            self.assertEqual((path, method), ("/user/repos", "POST"))
            self.assertTrue(fields["private"])
            self.assertFalse(fields["auto_init"])
            self.assertNotIn("namespace", fields)
            return dict(fields, owner=user)
        with patch.object(mirror, "gitee", api), patch.object(mirror, "OWNER", "example"):
            path, remote, repo, created = mirror.project()
            self.assertTrue(created and repo["private"])
            self.assertEqual(path, "/repos/example/fishmic")
            self.assertEqual(remote, "https://gitee.com/example/fishmic")
        with patch.object(mirror, "gitee", api), patch.object(mirror, "OWNER", "other"):
            with self.assertRaises(mirror.MirrorError):
                mirror.project()

    def test_attachment_pages(self):
        def api(path, **kwargs):
            if path.endswith("page=1"):
                return [dict(name=f"asset-{i}") for i in range(100)]
            self.assertTrue(path.endswith("page=2"))
            return [dict(name="last")]
        with patch.object(mirror, "gitee", api):
            self.assertEqual(len(mirror.assets_at("/test")), 101)

    def test_release_restart(self):
        release = dict(tag_name="v1.2.0", name="FishMic", prerelease=False,
                       body=mirror.UPSTREAM + "/releases/download/v1.2.0/a.apk",
                       assets=[dict(name=f, size=3, state="uploaded") for f in ["a.apk", "b.exe"]])
        releases, attachments = [], [{"name": "a.apk", "size": 3}]
        def api(path, method="GET", fields=None, **kwargs):
            if method == "POST":
                releases.append(dict(fields, id=1))
                return releases[0]
            if "/tags/" in path:
                return releases[0] if releases else None
            if "/attach_files" in path:
                return list(attachments)
            raise AssertionError("Unexpected request")
        def upload(path, name, data):
            self.assertEqual(name, "b.exe")
            attachments.append({"name": name, "size": len(data)})
        with patch.object(mirror, "gitee", api), patch.object(mirror, "upload", upload), \
                patch.object(mirror, "download", return_value=b"abc") as download:
            for _ in range(2):
                mirror.sync_release("/repos/test/fishmic", "https://gitee.com/test/fishmic", release, "sha")
            self.assertEqual(len(releases), 1)
            self.assertEqual(download.call_count, 1)
            self.assertTrue(releases[0]["body"].startswith("https://gitee.com/"))
            attachments[0]["size"] = 1
            with self.assertRaises(mirror.MirrorError):
                mirror.sync_release("/repos/test/fishmic", "", {**release, "body": releases[0]["body"]}, "sha")


if __name__ == "__main__":
    unittest.main()
