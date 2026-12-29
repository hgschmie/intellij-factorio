"""Offline tests for the package and publication boundary. No GitHub credentials required."""
from io import BytesIO
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import call, patch
from zipfile import ZipFile, ZipInfo

import analyzer_smoke
import release
from plugin_artifacts import EMMY, FDE, PLATFORMS, ROOT, check_emmy, check_machine, checksums, digest


def plugin(zip_file, name, plugin_id, number):
    jar = BytesIO()
    with ZipFile(jar, "w") as contents:
        contents.writestr("META-INF/plugin.xml",
                          f"<idea-plugin><id>{plugin_id}</id><version>{number}</version></idea-plugin>")
    zip_file.writestr(f"{name}/lib/plugin.jar", jar.getvalue())


def companion(path, *, wrong_pin=None, wrong_arch=None, mode=0o755):
    with ZipFile(path, "w") as z:
        plugin(z, EMMY, "com.cppcxy.Intellij-EmmyLua", "1.0.0-1")
        for target in PLATFORMS:
            prefix = f"{EMMY}/server/{target}/"
            z.writestr(prefix + "analyzer.lock", ("f" if target == wrong_pin else "a") * 40)
            arm = target.endswith("arm64") != (target == wrong_arch)
            windows = target.startswith("win32")
            if windows:
                data = b"MZ" + bytes(58) + b"@\0\0\0PE\0\0" + (b"\x64\xaa" if arm else b"\x64\x86")
            elif target.startswith("linux"):
                data = b"\x7fELF\x02\x01" + bytes(12) + (b"\xb7\0" if arm else b"\x3e\0") + b"GLIBC_2.34\0"
            else:
                data = b"\xcf\xfa\xed\xfe" + (b"\x0c" if arm else b"\x07") + b"\0\0\x01"
            info = ZipInfo(prefix + ("emmylua_ls.exe" if windows else "emmylua_ls"))
            info.external_attr = mode << 16
            z.writestr(info, data)
        for system, ext in (("mac", "dylib"), ("linux", "so"), ("windows", "dll")):
            for arch in ("arm64", "x64"):
                z.writestr(f"{EMMY}/debugger/emmy/{system}/{arch}/emmy_core.{ext}", b"test")


class PackageTests(unittest.TestCase):
    def setUp(self):
        build = ROOT / "build"
        build.mkdir(exist_ok=True)
        tmp = tempfile.TemporaryDirectory(dir=build)
        self.addCleanup(tmp.cleanup)
        self.repo = Path(tmp.name)
        self.package = self.repo / "candidate"
        self.upload = self.package / "upload"
        self.upload.mkdir(parents=True)
        self.emmy = self.upload / f"{EMMY}-1.0.0-1.zip"
        self.fde = self.upload / f"{FDE}-1.0.0.zip"
        companion(self.emmy)
        with ZipFile(self.fde, "w") as z:
            plugin(z, FDE, "de.softwareforge.factorio", "1.0.0")
            z.writestr(f"{FDE}/fmtk/BUILD.txt", "b" * 40)
            for name in ("fmtk-cli.js", "LICENSE.txt", "THIRD-PARTY-NOTICES.txt"):
                z.writestr(f"{FDE}/fmtk/{name}", b"test")
        (self.repo / "build.gradle.kts").write_text('version = "1.0.0"\n')
        (self.repo / "emmy-analyzer.lock").write_text("a" * 40)
        (self.repo / "toolkit.lock").write_text("b" * 40)
        (self.repo / "lsp4ij.lock").write_text("{}")
        sums = self.upload / "SHA256SUMS"
        sums.write_text(checksums([self.fde, self.emmy]))
        self.manifest = dict(client_source="checkout", client_commit="e"*40, client_dirty=False,
                             commit="c"*40, dirty=False, fde="1.0.0", emmy="1.0.0-1",
                             analyzer_smoke={"sha256": digest(self.emmy), "platforms": list(PLATFORMS)},
                             fmtk="b"*40, analyzer="a"*40, lsp4ij={}, checksums=digest(sums))
        (self.package / "manifest.json").write_text(json.dumps(self.manifest))
        self.notes = "\n".join(f"{release.URL}/releases/download/v1.0.0/{p.name}" for p in self.upload.iterdir())
        self.notes += "\n" + "\n".join(f"{release.URL}/archive/refs/tags/v1.0.0.{ext}" for ext in ("zip", "tar.gz"))
        self.state = {"branch": "main", "status": "", "rev-parse": "c"*40, "show": self.notes}
        mock_git = patch("release.git", side_effect=lambda cwd, cmd, *args: self.state[cmd])
        mock_git.start()
        self.addCleanup(mock_git.stop)

    def preview(self):
        return release.plan(self.repo, self.package)

    def test_deterministic_preview_binds_notes_and_exact_assets(self):
        first = self.preview()
        self.assertEqual(first, self.preview())
        self.assertEqual(set(first["assets"]), {self.emmy.name, self.fde.name, "SHA256SUMS"})
        self.state["show"] += "\nChanged"
        self.assertNotEqual(release.fingerprint(first), release.fingerprint(self.preview()))

    def test_rejects_unrelated_or_modified_uploads(self):
        (self.upload / "extra").write_bytes(b"")
        with self.assertRaisesRegex(ValueError, "two plugin"):
            self.preview()
        (self.upload / "extra").unlink()
        self.fde.write_bytes(b"stale")
        with self.assertRaisesRegex(ValueError, "checksums"):
            self.preview()

    def test_linux_minimum_and_checksum_order(self):
        with self.assertRaisesRegex(ValueError, "glibc"):
            check_machine("linux-x64", b"\x7fELF\x02\x01" + bytes(12) + b"\x3e\0GLIBC_2.34\0GLIBC_2.35\0")
        (self.repo / "zzz").mkdir()
        moved = self.emmy.rename(self.repo / "zzz" / self.emmy.name)
        self.assertEqual((self.upload / "SHA256SUMS").read_text(), checksums([self.fde, moved]))

    def test_checks_each_architecture_and_pin(self):
        for target in PLATFORMS:
            for key in ("wrong_pin", "wrong_arch"):
                with self.subTest(key=key, target=target):
                    companion(self.emmy, **{key: target})
                    with self.assertRaisesRegex(ValueError, target):
                        check_emmy(self.emmy, "a" * 40)
        companion(self.emmy, mode=0o644)
        with self.assertRaisesRegex(ValueError, "permissions"):
            check_emmy(self.emmy, "a" * 40)

    def test_smoke_tests_run_the_packaged_servers_and_scope_rosetta_to_windows_x64(self):
        def check_command(command, *, cwd, **options):
            target = cwd.name
            windows = target.startswith("win32-")
            binary = self.repo / target / ("emmylua_ls.exe" if windows else "emmylua_ls")
            with ZipFile(self.emmy) as z:
                self.assertEqual(binary.read_bytes(), z.read(f"{EMMY}/server/{target}/{binary.name}"))
            self.assertTrue(options["check"])
            self.assertEqual("ROSETTA_ADVERTISE_AVX=0" in command, target == "win32-x64")
            if target.startswith("darwin-"):
                self.assertEqual(command[-1], binary)
                return
            self.assertEqual(command[:2], ["docker", "run"])
            self.assertEqual(command[command.index("--network") + 1], "none")
            self.assertIn("linux/amd64" if target.endswith("-x64") else "linux/arm64", command)
            self.assertEqual(command[-1], "/server/" + binary.name)
            self.assertIn(f"{binary.parent}:/server:ro", command)
            if target == "win32-x64":
                flag = command.index("ROSETTA_ADVERTISE_AVX=0")
                self.assertEqual(command[flag - 1], "-e")
                self.assertLess(flag, command.index("fde-analyzer-wine:amd64-sid"))

        with patch.object(analyzer_smoke, "ROOT", self.repo), patch("builtins.print"), \
                patch("analyzer_smoke.subprocess.run", side_effect=check_command) as run:
            receipt = analyzer_smoke.smoke_test(self.emmy, "1.0.0-1", self.repo)
        self.assertEqual(receipt, self.manifest["analyzer_smoke"])
        self.assertEqual([c.kwargs["cwd"].name for c in run.call_args_list], list(PLATFORMS))

    def test_analyzer_failure_stops_without_retry(self):
        failure = subprocess.CalledProcessError(1, "probe")
        with patch.object(analyzer_smoke, "ROOT", self.repo), patch("builtins.print"), \
                patch("analyzer_smoke.subprocess.run", side_effect=failure) as run:
            with self.assertRaises(subprocess.CalledProcessError):
                analyzer_smoke.smoke_test(self.emmy, "1.0.0-1", self.repo)
            run.assert_called_once()

    def test_release_requires_all_platforms_for_the_tested_companion(self):
        receipt = self.manifest.pop("analyzer_smoke")
        for evidence in (None, dict(receipt, sha256="f"*64), dict(receipt, platforms=list(PLATFORMS[:-1]))):
            if evidence:
                self.manifest["analyzer_smoke"] = evidence
            (self.package / "manifest.json").write_text(json.dumps(self.manifest))
            with self.assertRaisesRegex(ValueError, "six-platform"):
                self.preview()

    def test_release_requires_clean_source_or_approved_archive(self):
        path = self.package / "manifest.json"
        del self.manifest["client_commit"]
        del self.manifest["analyzer_smoke"]
        path.write_text(json.dumps(self.manifest))
        with self.assertRaisesRegex(ValueError, "source revision"):
            self.preview()
        self.manifest.update(client_source="archive", client_sha256=digest(self.emmy))
        path.write_text(json.dumps(self.manifest))
        for approval in (None, "f"*64):
            with self.assertRaisesRegex(ValueError, "approved-emmy"):
                release.plan(self.repo, self.package, approval)
        release.plan(self.repo, self.package, digest(self.emmy))

    def test_rejects_dirty_moved_or_development_sources(self):
        for key, value in (("branch", "work"), ("status", " M x"), ("rev-parse", "d"*40), ("show", "stale")):
            with self.subTest(key=key), patch.dict(self.state, {key: value}), self.assertRaises(ValueError):
                self.preview()
        (self.repo / "build.gradle.kts").write_text('version = "1.0.0-dev"\n')
        with self.assertRaisesRegex(ValueError, "Development"):
            self.preview()

    def draft(self, plan):
        return dict(id=1, tag_name=plan["tag"], name=plan["title"], body=plan["notes"], draft=True,
                     prerelease=False, assets=[dict(name=n, digest="sha256:"+h, state="uploaded")
                                               for n,h in plan["assets"].items()])

    def test_draft_must_match_before_publication(self):
        plan = self.preview()
        draft = self.draft(plan)
        corrupt = dict(draft, assets=draft["assets"][:-1])
        with patch("release.publish_tag"), patch("release.api", side_effect=[[[draft]], corrupt]) as api:
            with self.assertRaisesRegex(ValueError, "Hosted files"):
                release.publish(self.repo, self.package, plan)
            self.assertEqual(api.call_count, 2)
            self.assertFalse(any("PATCH" in call.args for call in api.call_args_list))


    def test_retry_fetches_existing_signed_tag_and_never_forces(self):
        plan = self.preview()
        ref = "refs/tags/v1.0.0"
        url = release.URL + ".git"
        responses = {("remote", "get-url"): url, ("tag", "--list"): "",
                     ("ls-remote", "--refs"): "signed-tag", ("rev-parse", ref): "signed-tag",
                     ("rev-parse", ref + "^{commit}"): plan["commit"]}
        with patch("release.git", side_effect=lambda root, *args: responses.get(args[:2])) as git, \
                patch("release.api", return_value={"object": {"type": "tag", "sha": "signed-tag"}}):
            release.publish_tag(self.repo, plan)
            git.assert_has_calls([
                call(self.repo, "fetch", "--no-tags", url, f"{ref}:{ref}"),
                call(self.repo, "verify-tag", ref),
                call(self.repo, "rev-parse", ref + "^{commit}"),
                call(self.repo, "push", "--atomic", "origin", plan["commit"] + ":refs/heads/main", f"{ref}:{ref}")
            ])
            self.assertFalse(any("-s" in c.args for c in git.call_args_list))

    def test_preview_or_stale_approval_never_publishes(self):
        with patch.object(release, "ROOT", self.repo), patch("release.publish") as publish, patch("builtins.print"):
            with patch("sys.argv", ["release.py", str(self.package)]):
                release.main()
            with patch("sys.argv", ["release.py", str(self.package), "--publish", "old"]), self.assertRaises(ValueError):
                release.main()
            publish.assert_not_called()

    def test_changed_asset_after_preview_stops_before_tag_push(self):
        plan = self.preview()
        (self.repo / "build").mkdir()
        self.fde.write_bytes(b"changed after preview")
        with patch("release.api", return_value=[]), patch("release.publish_tag") as tag, \
                patch("release.subprocess.run") as create:
            with self.assertRaisesRegex(ValueError, "changed after preview"):
                release.publish(self.repo, self.package, plan)
            tag.assert_not_called()
            create.assert_not_called()

    def test_creates_private_draft_with_only_the_validated_assets(self):
        plan = self.preview()
        draft = self.draft(plan)
        final = dict(draft, draft=False, html_url="test")
        self.assertFalse((self.repo / "build").exists())

        def check_upload(args, check):
            self.assertTrue(check)
            self.assertEqual(args[:3], ["gh", "release", "create"])
            self.assertIn("--draft", args)
            self.assertIn("--verify-tag", args)
            notes = args.index("--notes-file") + 1
            self.assertEqual(args[notes].read_text().strip(), plan["notes"])
            self.assertEqual({p.name: digest(p) for p in args[notes + 1:]}, plan["assets"])

        with patch("release.publish_tag") as tag, patch("builtins.print"), \
                patch("release.api", side_effect=[[], draft, {}, final]), \
                patch("release.subprocess.run", side_effect=check_upload) as create, \
                patch("release.subprocess.check_output", return_value=b"1"):
            release.publish(self.repo, self.package, plan)
            tag.assert_called_once_with(self.repo, plan)
            create.assert_called_once()

    def test_resumes_only_a_matching_draft(self):
        plan = self.preview()
        draft = self.draft(plan)
        final = dict(draft, draft=False, html_url="test")
        with patch("release.publish_tag"), patch("builtins.print"), \
                patch("release.api", side_effect=[[[draft]], draft, {}, final]) as api:
            release.publish(self.repo, self.package, plan)
            self.assertEqual(api.call_args_list[1:], [
                call("releases/1"), call("releases/1", "--method", "PATCH", "-F", "draft=false"), call("releases/1")
            ])
        for hosted in (final, dict(draft, body="changed")):
            with patch("release.publish_tag") as tag, patch("release.api", return_value=[[hosted]]), \
                    self.assertRaises(ValueError):
                release.publish(self.repo, self.package, plan)
            tag.assert_not_called()


if __name__ == "__main__":
    unittest.main()
