#!/usr/bin/env python3
# MIT License
# Copyright (c) 2026 DuoShell Contributors
#
# Unit tests for scripts/generate_altstore_source.py.

from __future__ import annotations

import json
import pathlib
import plistlib
import subprocess
import sys
import tempfile
import unittest
import urllib.parse

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent
GENERATOR = REPO_ROOT / "scripts" / "generate_altstore_source.py"
INFO_PLIST = REPO_ROOT / "iosApp" / "DuoShellIOS" / "Info.plist"
PROJECT_YML = REPO_ROOT / "iosApp" / "project.yml"
ICON_PATH = REPO_ROOT / "iosApp" / "DuoShellIOS" / "Assets.xcassets" / "AppIcon.appiconset" / "AppIcon-1024.png"


def run_generator(
    repo: str,
    releases_payload: object,
    out_dir: pathlib.Path,
    extra_args: list[str] | None = None,
) -> subprocess.CompletedProcess[str]:
    releases_file = out_dir.parent / "releases.json"
    releases_file.write_text(json.dumps(releases_payload), encoding="utf-8")
    cmd = [
        sys.executable,
        str(GENERATOR),
        "--repo",
        repo,
        "--releases-json",
        str(releases_file),
        "--output-dir",
        str(out_dir),
        "--info-plist",
        str(INFO_PLIST),
        "--project-yml",
        str(PROJECT_YML),
        "--icon-path",
        str(ICON_PATH),
    ]
    if extra_args:
        cmd.extend(extra_args)
    return subprocess.run(cmd, capture_output=True, text=True, check=False)


class GenerateAltStoreSourceTests(unittest.TestCase):
    def test_multi_release_paginated_fixture(self) -> None:
        paginated_releases = [
            [
                {
                    "tag_name": "v0.1.0",
                    "draft": False,
                    "prerelease": False,
                    "published_at": "2026-12-29T11:12:29Z",
                    "html_url": "https://github.com/xxb/DuoShell/releases/tag/v0.1.0",
                    "body": "Android only release.",
                    "assets": [
                        {
                            "name": "DuoShell-v0.1.0-release.apk",
                            "size": 39220051,
                            "browser_download_url": "https://github.com/xxb/DuoShell/releases/download/v0.1.0/DuoShell-v0.1.0-release.apk",
                        }
                    ],
                },
                {
                    "tag_name": "v0.3.0",
                    "draft": True,
                    "prerelease": False,
                    "published_at": "2027-01-05T00:00:00Z",
                    "html_url": "https://github.com/xxb/DuoShell/releases/tag/v0.3.0",
                    "body": "Draft release.",
                    "assets": [
                        {
                            "name": "DuoShell-v0.3.0-ios-unsigned.ipa",
                            "size": 12345,
                            "browser_download_url": "https://github.com/xxb/DuoShell/releases/download/v0.3.0/DuoShell-v0.3.0-ios-unsigned.ipa",
                        }
                    ],
                },
                {
                    "tag_name": "v0.2.2-beta.1",
                    "draft": False,
                    "prerelease": True,
                    "published_at": "2027-01-04T00:00:00Z",
                    "html_url": "https://github.com/xxb/DuoShell/releases/tag/v0.2.2-beta.1",
                    "body": "Prerelease.",
                    "assets": [
                        {
                            "name": "DuoShell-v0.2.2-beta.1-ios-unsigned.ipa",
                            "size": 12345,
                            "browser_download_url": "https://github.com/xxb/DuoShell/releases/download/v0.2.2-beta.1/DuoShell-v0.2.2-beta.1-ios-unsigned.ipa",
                        }
                    ],
                },
            ],
            [
                {
                    "tag_name": "v0.2.0",
                    "draft": False,
                    "prerelease": False,
                    "published_at": "2027-01-01T10:00:00Z",
                    "html_url": "https://github.com/xxb/DuoShell/releases/tag/v0.2.0",
                    "body": (
                        "### Downloads (`v0.2.0` · build `200000`)\n\n"
                        "| Platform | Artifact |\n| :--- | :--- |\n| iOS | Unsigned IPA |\n\n"
                        "> **iOS / iPadOS Sideloading**: install via SideStore.\n\n"
                        "## What's Changed\n* feat: initial unsigned IPA\n"
                    ),
                    "assets": [
                        {
                            "name": "DuoShell-v0.2.0-release.apk",
                            "size": 40000000,
                            "browser_download_url": "https://github.com/xxb/DuoShell/releases/download/v0.2.0/DuoShell-v0.2.0-release.apk",
                        },
                        {
                            "name": "DuoShell-v0.2.0-ios-unsigned.ipa",
                            "size": 25000000,
                            "digest": "sha256:" + ("a" * 64),
                            "browser_download_url": "https://github.com/xxb/DuoShell/releases/download/v0.2.0/DuoShell-v0.2.0-ios-unsigned.ipa",
                        },
                    ],
                },
                {
                    "tag_name": "v0.2.1",
                    "draft": False,
                    "prerelease": False,
                    "published_at": "2027-01-02T12:00:00Z",
                    "html_url": "https://github.com/xxb/DuoShell/releases/tag/v0.2.1",
                    "body": (
                        "### Downloads (`v0.2.1` · build `200100`)\n\n"
                        "| Platform | Artifact |\n| :--- | :--- |\n| iOS | Unsigned IPA |\n\n"
                        "> **iOS / iPadOS Sideloading**: install via SideStore.\n\n"
                        "## What's Changed\n* fix: minor keyboard fix\n"
                    ),
                    "assets": [
                        {
                            "name": "DuoShell-v0.2.1-ios-unsigned.ipa",
                            "size": 26000000,
                            "digest": "sha256:" + ("B" * 64),
                            "browser_download_url": "https://github.com/xxb/DuoShell/releases/download/v0.2.1/DuoShell-v0.2.1-ios-unsigned.ipa",
                        },
                    ],
                },
            ],
        ]

        with tempfile.TemporaryDirectory() as tmp:
            out_dir = pathlib.Path(tmp) / "site"
            result = run_generator("xxb/DuoShell", paginated_releases, out_dir)
            self.assertEqual(result.returncode, 0, msg=result.stderr)

            source_path = out_dir / "altstore-source.json"
            icon_path = out_dir / "icon.png"
            nojekyll_path = out_dir / ".nojekyll"
            index_path = out_dir / "index.html"

            self.assertTrue(source_path.is_file())
            self.assertTrue(icon_path.is_file())
            self.assertTrue(nojekyll_path.is_file())
            self.assertTrue(index_path.is_file())
            self.assertEqual(icon_path.read_bytes(), ICON_PATH.read_bytes())

            source = json.loads(source_path.read_text(encoding="utf-8"))
            self.assertEqual(source["sourceURL"], "https://xxb.github.io/DuoShell/altstore-source.json")
            self.assertEqual(source["iconURL"], "https://xxb.github.io/DuoShell/icon.png")
            self.assertEqual(source["featuredApps"], ["dev.duoshell.ios"])

            app = source["apps"][0]
            self.assertEqual(app["bundleIdentifier"], "dev.duoshell.ios")
            self.assertEqual([v["version"] for v in app["versions"]], ["0.2.1", "0.2.0"])
            self.assertEqual([v["buildVersion"] for v in app["versions"]], ["200100", "200000"])
            self.assertEqual(app["versions"][0]["minOSVersion"], "16.0")
            self.assertEqual(app["versions"][0]["sha256"], "b" * 64)
            self.assertEqual(app["versions"][1]["sha256"], "a" * 64)
            self.assertTrue(app["versions"][0]["localizedDescription"].startswith("## What's Changed"))
            self.assertNotIn("### Downloads", app["versions"][0]["localizedDescription"])

            # Legacy top-level fields mirror latest version
            self.assertEqual(app["version"], "0.2.1")
            self.assertEqual(app["versionDate"], "2027-01-02T12:00:00Z")
            self.assertEqual(app["downloadURL"], app["versions"][0]["downloadURL"])
            self.assertEqual(app["size"], 26000000)

            plist_data = plistlib.loads(INFO_PLIST.read_bytes())
            expected_privacy = {
                k: v.strip()
                for k, v in plist_data.items()
                if isinstance(k, str) and k.endswith("UsageDescription") and isinstance(v, str)
            }
            self.assertEqual(app["appPermissions"]["entitlements"], [])
            self.assertEqual(app["appPermissions"]["privacy"], expected_privacy)

            self.assertEqual(len(source["news"]), 2)
            self.assertEqual(source["news"][0]["identifier"], "duoshell-release-v0.2.1")

            encoded_url = urllib.parse.quote(source["sourceURL"], safe="")
            index_html = index_path.read_text(encoding="utf-8")
            self.assertIn(f"sidestore://source?url={encoded_url}", index_html)
            self.assertIn(f"altstore://source?url={encoded_url}", index_html)
            self.assertIn("DuoShell-v0.2.1-ios-unsigned.ipa", index_html)

    def test_empty_ios_releases_fixture(self) -> None:
        releases = [
            {
                "tag_name": "v0.1.0",
                "draft": False,
                "prerelease": False,
                "published_at": "2026-12-29T11:12:29Z",
                "html_url": "https://github.com/xxb/DuoShell/releases/tag/v0.1.0",
                "body": "Android only.",
                "assets": [
                    {
                        "name": "DuoShell-v0.1.0-release.apk",
                        "size": 39220051,
                        "browser_download_url": "https://github.com/xxb/DuoShell/releases/download/v0.1.0/DuoShell-v0.1.0-release.apk",
                    }
                ],
            }
        ]

        with tempfile.TemporaryDirectory() as tmp:
            out_dir = pathlib.Path(tmp) / "site"
            result = run_generator("xxb/DuoShell", releases, out_dir)
            self.assertEqual(result.returncode, 0, msg=result.stderr)

            source = json.loads((out_dir / "altstore-source.json").read_text(encoding="utf-8"))
            app = source["apps"][0]
            self.assertEqual(app["versions"], [])
            self.assertEqual(source["news"], [])
            self.assertNotIn("downloadURL", app)
            self.assertNotIn("version", app)

            index_html = (out_dir / "index.html").read_text(encoding="utf-8")
            self.assertIn("No iOS IPA release published yet", index_html)
            self.assertNotIn("ios-unsigned.ipa</a>", index_html)

    def test_mixed_case_owner_and_source_base_url_override(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            out_default = pathlib.Path(tmp) / "default"
            r1 = run_generator("OwnerMixed/DuoShell", [], out_default)
            self.assertEqual(r1.returncode, 0, msg=r1.stderr)
            s1 = json.loads((out_default / "altstore-source.json").read_text(encoding="utf-8"))
            self.assertEqual(s1["sourceURL"], "https://ownermixed.github.io/DuoShell/altstore-source.json")
            self.assertEqual(s1["website"], "https://github.com/OwnerMixed/DuoShell")

            out_override = pathlib.Path(tmp) / "override"
            r2 = run_generator(
                "OwnerMixed/DuoShell",
                [],
                out_override,
                extra_args=["--source-base-url", "https://apps.example.org/duoshell/"],
            )
            self.assertEqual(r2.returncode, 0, msg=r2.stderr)
            s2 = json.loads((out_override / "altstore-source.json").read_text(encoding="utf-8"))
            self.assertEqual(s2["sourceURL"], "https://apps.example.org/duoshell/altstore-source.json")
            self.assertEqual(s2["iconURL"], "https://apps.example.org/duoshell/icon.png")


if __name__ == "__main__":
    unittest.main()
