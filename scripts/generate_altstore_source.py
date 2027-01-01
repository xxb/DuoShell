#!/usr/bin/env python3
# MIT License
# Copyright (c) 2026 DuoShell Contributors
#
# Deterministic AltStore & SideStore source JSON and landing page generator
# powered by GitHub Releases metadata and single-source iOS project config.

from __future__ import annotations

import argparse
import html
import json
import pathlib
import plistlib
import re
import shutil
import sys
import urllib.parse
from typing import Any

STRICT_TAG_RE = re.compile(r"^v([0-9]+)\.([0-9]+)\.([0-9]+)$")
SHA256_DIGEST_RE = re.compile(r"^sha256:([0-9a-fA-F]{64})$")
BUNDLE_ID_RE = re.compile(r'^\s*PRODUCT_BUNDLE_IDENTIFIER:\s*["\']?([^"\'\s]+)["\']?\s*$', re.MULTILINE)
MIN_IOS_RE = re.compile(r'^\s*IPHONEOS_DEPLOYMENT_TARGET:\s*["\']?([^"\'\s]+)["\']?\s*$', re.MULTILINE)
REPO_RE = re.compile(r"^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
MAX_DESC_LEN = 4000
MAX_NEWS_ITEMS = 10


def fail(message: str) -> None:
    print(f"ERROR: {message}", file=sys.stderr)
    raise SystemExit(1)


def calc_version_code(major: int, minor: int, patch: int) -> int:
    if not (0 <= major <= 20 and 0 <= minor <= 999 and 0 <= patch <= 999):
        fail(
            f"SemVer {major}.{minor}.{patch} exceeds build number bounds "
            "(major 0..20, minor 0..999, patch 0..999)."
        )
    return max(1, major * 100_000_000 + minor * 100_000 + patch * 100)


def load_privacy_permissions(info_plist_path: pathlib.Path) -> dict[str, str]:
    if not info_plist_path.is_file():
        fail(f"Info.plist not found: {info_plist_path}")
    try:
        data = plistlib.loads(info_plist_path.read_bytes())
    except Exception as exc:
        fail(f"Failed to parse Info.plist '{info_plist_path}': {exc}")
    if not isinstance(data, dict):
        fail(f"Info.plist root must be a dictionary: {info_plist_path}")

    privacy: dict[str, str] = {}
    for key in sorted(data.keys()):
        if isinstance(key, str) and key.endswith("UsageDescription"):
            value = data[key]
            if isinstance(value, str) and value.strip():
                privacy[key] = value.strip()

    if not privacy:
        fail(f"No non-empty *UsageDescription keys found in {info_plist_path}")
    return privacy


def load_project_metadata(project_yml_path: pathlib.Path) -> tuple[str, str]:
    if not project_yml_path.is_file():
        fail(f"project.yml not found: {project_yml_path}")
    text = project_yml_path.read_text(encoding="utf-8")

    bundle_candidates = [
        m.group(1).strip()
        for m in BUNDLE_ID_RE.finditer(text)
        if not m.group(1).strip().endswith(".tests")
    ]
    if not bundle_candidates:
        fail(f"PRODUCT_BUNDLE_IDENTIFIER not found in {project_yml_path}")
    bundle_id = bundle_candidates[0]

    min_os_match = MIN_IOS_RE.search(text)
    if not min_os_match:
        fail(f"IPHONEOS_DEPLOYMENT_TARGET not found in {project_yml_path}")
    min_os = min_os_match.group(1).strip()

    return bundle_id, min_os


def flatten_releases(raw_data: Any) -> list[dict[str, Any]]:
    if not isinstance(raw_data, list):
        fail("Releases JSON must be a JSON array (or paginated array of arrays).")
    releases: list[dict[str, Any]] = []
    for item in raw_data:
        if isinstance(item, list):
            for sub in item:
                if isinstance(sub, dict):
                    releases.append(sub)
        elif isinstance(item, dict):
            releases.append(item)
    return releases


def select_ipa_asset(assets: Any, major: int, minor: int, patch: int) -> dict[str, Any] | None:
    if not isinstance(assets, list):
        return None
    preferred_name = f"DuoShell-v{major}.{minor}.{patch}-ios-unsigned.ipa"
    exact_match: dict[str, Any] | None = None
    unsigned_match: dict[str, Any] | None = None
    any_ipa_match: dict[str, Any] | None = None

    for asset in assets:
        if not isinstance(asset, dict):
            continue
        name = asset.get("name")
        download_url = asset.get("browser_download_url")
        if not isinstance(name, str) or not isinstance(download_url, str) or not download_url.strip():
            continue
        if name == preferred_name:
            exact_match = asset
            break
        if name.endswith("-ios-unsigned.ipa") and unsigned_match is None:
            unsigned_match = asset
        elif name.endswith(".ipa") and any_ipa_match is None:
            any_ipa_match = asset

    return exact_match or unsigned_match or any_ipa_match


def clean_release_notes(body: str, tag_name: str) -> str:
    raw = (body or "").replace("\r\n", "\n").replace("\r", "\n")
    marker = "## What's Changed"
    marker_idx = raw.find(marker)
    if marker_idx != -1:
        cleaned = raw[marker_idx:]
    else:
        kept_lines: list[str] = []
        in_sideload_quote = False
        in_downloads_header = False
        for line in raw.splitlines():
            stripped = line.strip()
            if stripped.startswith("### Downloads"):
                in_downloads_header = True
                continue
            if stripped.startswith("> **iOS / iPadOS Sideloading**"):
                in_sideload_quote = True
                continue
            if in_sideload_quote:
                if stripped.startswith(">"):
                    continue
                in_sideload_quote = False
                if not stripped:
                    continue
            if stripped.startswith("|") and stripped.endswith("|"):
                continue
            if in_downloads_header and not stripped:
                continue
            in_downloads_header = False
            kept_lines.append(line)
        cleaned = "\n".join(kept_lines)

    cleaned = re.sub(r"\n{3,}", "\n\n", cleaned).strip()
    if not cleaned:
        return f"DuoShell {tag_name} for iOS / iPadOS."
    if len(cleaned) > MAX_DESC_LEN:
        return cleaned[: MAX_DESC_LEN - 3].rstrip() + "..."
    return cleaned


def extract_sha256(asset: dict[str, Any]) -> str | None:
    digest = asset.get("digest")
    if not isinstance(digest, str):
        return None
    match = SHA256_DIGEST_RE.match(digest.strip())
    if not match:
        return None
    return match.group(1).lower()


def build_versions_and_news(
    releases: list[dict[str, Any]],
    bundle_id: str,
    min_os: str,
) -> tuple[list[dict[str, Any]], list[dict[str, Any]]]:
    candidates: list[tuple[tuple[int, int, int], dict[str, Any], dict[str, Any]]] = []

    for release in releases:
        if release.get("draft") is True or release.get("prerelease") is True:
            continue
        tag_name = release.get("tag_name")
        if not isinstance(tag_name, str):
            continue
        match = STRICT_TAG_RE.match(tag_name.strip())
        if not match:
            continue
        major, minor, patch = int(match.group(1)), int(match.group(2)), int(match.group(3))
        asset = select_ipa_asset(release.get("assets"), major, minor, patch)
        if asset is None:
            continue

        version = f"{major}.{minor}.{patch}"
        build_version = str(calc_version_code(major, minor, patch))
        date = release.get("published_at") or release.get("created_at") or ""
        if not isinstance(date, str) or not date.strip():
            continue
        date = date.strip()
        size_raw = asset.get("size")
        size = int(size_raw) if isinstance(size_raw, int) and size_raw >= 0 else 0
        description = clean_release_notes(str(release.get("body") or ""), tag_name)

        version_entry: dict[str, Any] = {
            "version": version,
            "buildVersion": build_version,
            "date": date,
            "localizedDescription": description,
            "downloadURL": str(asset["browser_download_url"]).strip(),
            "size": size,
            "minOSVersion": min_os,
        }
        sha256 = extract_sha256(asset)
        if sha256 is not None:
            version_entry["sha256"] = sha256

        html_url = str(release.get("html_url") or "").strip()
        news_entry: dict[str, Any] = {
            "title": f"DuoShell {tag_name}",
            "identifier": f"duoshell-release-{tag_name}",
            "caption": f"DuoShell {tag_name} for iOS / iPadOS is now available.",
            "date": date,
            "tintColor": "#39C5CF",
            "url": html_url,
            "appID": bundle_id,
            "notify": True,
        }
        candidates.append(((major, minor, patch), version_entry, news_entry))

    candidates.sort(key=lambda item: item[0], reverse=True)

    seen_keys: set[tuple[str, str]] = set()
    versions: list[dict[str, Any]] = []
    news: list[dict[str, Any]] = []
    for _semver_key, version_entry, news_entry in candidates:
        dedup_key = (version_entry["version"], version_entry["buildVersion"])
        if dedup_key in seen_keys:
            continue
        seen_keys.add(dedup_key)
        versions.append(version_entry)
        if len(news) < MAX_NEWS_ITEMS:
            news.append(news_entry)

    return versions, news


def build_source_document(
    repo: str,
    source_base_url: str,
    bundle_id: str,
    privacy_permissions: dict[str, str],
    versions: list[dict[str, Any]],
    news: list[dict[str, Any]],
) -> dict[str, Any]:
    source_url = f"{source_base_url}/altstore-source.json"
    icon_url = f"{source_base_url}/icon.png"
    website_url = f"https://github.com/{repo}"

    app_entry: dict[str, Any] = {
        "name": "DuoShell",
        "bundleIdentifier": bundle_id,
        "developerName": "DuoShell Contributors",
        "subtitle": "Cyberdeck split-thumb SSH client for iPad & iPhone",
        "localizedDescription": (
            "Cross-platform Kotlin Multiplatform + Compose Multiplatform Cyberdeck split-thumb SSH client "
            "powered by SwiftNIO SSH, Apple Keychain, TOFU host-key verification, CryptoKit Ed25519, "
            "hardware keyboard forwarding, and modular DuoIME Chinese input."
        ),
        "iconURL": icon_url,
        "tintColor": "#39C5CF",
        "category": "developer",
    }

    if versions:
        latest = versions[0]
        app_entry["version"] = latest["version"]
        app_entry["versionDate"] = latest["date"]
        app_entry["versionDescription"] = latest["localizedDescription"]
        app_entry["downloadURL"] = latest["downloadURL"]
        app_entry["size"] = latest["size"]

    app_entry["versions"] = versions
    app_entry["appPermissions"] = {
        "entitlements": [],
        "privacy": privacy_permissions,
    }

    return {
        "name": "DuoShell",
        "identifier": "dev.duoshell.source",
        "subtitle": "Cyberdeck split-thumb SSH client for iPad & iPhone",
        "description": (
            "Official AltStore & SideStore source for DuoShell — open-source cross-platform Cyberdeck SSH "
            "client built with Kotlin Multiplatform, Compose Multiplatform, SwiftNIO SSH, and DuoIME."
        ),
        "sourceURL": source_url,
        "iconURL": icon_url,
        "headerURL": icon_url,
        "website": website_url,
        "tintColor": "#39C5CF",
        "nsfw": False,
        "featuredApps": [bundle_id],
        "apps": [app_entry],
        "news": news,
    }


def render_landing_page(
    repo: str,
    source_url: str,
    latest_version: dict[str, Any] | None,
) -> str:
    encoded_source = urllib.parse.quote(source_url, safe="")
    sidestore_href = html.escape(f"sidestore://source?url={encoded_source}", quote=True)
    altstore_href = html.escape(f"altstore://source?url={encoded_source}", quote=True)
    escaped_source_url = html.escape(source_url, quote=True)
    escaped_repo = html.escape(repo, quote=True)
    releases_url = html.escape(f"https://github.com/{repo}/releases", quote=True)

    if latest_version is not None:
        ver_label = html.escape(f"v{latest_version['version']} (build {latest_version['buildVersion']})", quote=True)
        dl_url = html.escape(str(latest_version["downloadURL"]), quote=True)
        size_mib = latest_version.get("size", 0) / (1024 * 1024)
        size_text = f"{size_mib:.1f} MiB" if size_mib > 0 else "unsigned arm64"
        status_html = (
            f'<div class="badge">Latest iOS IPA: <span>{ver_label}</span></div>'
            f'<p class="meta">Direct unsigned IPA download: '
            f'<a href="{dl_url}">DuoShell-v{html.escape(latest_version["version"], quote=True)}-ios-unsigned.ipa</a> '
            f'({html.escape(size_text, quote=True)})</p>'
        )
    else:
        status_html = (
            '<div class="badge pending">No iOS IPA release published yet</div>'
            '<p class="meta">Add this source now — it updates automatically once the first dual-platform release with an unsigned arm64 IPA is published.</p>'
        )

    return f"""<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>DuoShell — SideStore &amp; AltStore Source</title>
  <style>
    :root {{
      --bg: #0D1117;
      --panel: #161B22;
      --border: #30363D;
      --text: #E6EDF3;
      --muted: #8B949E;
      --cyan: #39C5CF;
      --green: #00F59B;
      --amber: #FFB000;
    }}
    * {{ box-sizing: border-box; }}
    body {{
      margin: 0;
      padding: 2rem 1rem 3rem;
      background: var(--bg);
      color: var(--text);
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", ui-sans-serif, system-ui, sans-serif;
      line-height: 1.55;
      display: flex;
      justify-content: center;
    }}
    main {{
      width: 100%;
      max-width: 680px;
      background: var(--panel);
      border: 1px solid var(--border);
      border-radius: 16px;
      padding: 2rem 1.75rem;
    }}
    .hero {{
      display: flex;
      align-items: center;
      gap: 1.25rem;
      margin-bottom: 1.25rem;
    }}
    .hero img {{
      width: 84px;
      height: 84px;
      border-radius: 19px;
      border: 1px solid var(--border);
      flex-shrink: 0;
    }}
    h1 {{
      margin: 0;
      font-size: 1.75rem;
      letter-spacing: -0.02em;
    }}
    .subtitle {{
      margin: 0.25rem 0 0;
      color: var(--muted);
      font-size: 0.98rem;
    }}
    .badge {{
      display: inline-block;
      margin: 0.25rem 0 0.5rem;
      padding: 0.28rem 0.7rem;
      border-radius: 999px;
      border: 1px solid var(--cyan);
      color: var(--cyan);
      font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
      font-size: 0.85rem;
    }}
    .badge span {{ color: var(--green); font-weight: 600; }}
    .badge.pending {{ border-color: var(--amber); color: var(--amber); }}
    .meta {{ margin: 0.25rem 0 1.25rem; color: var(--muted); font-size: 0.9rem; }}
    .actions {{
      display: flex;
      flex-wrap: wrap;
      gap: 0.75rem;
      margin: 1rem 0 1.5rem;
    }}
    .btn {{
      display: inline-flex;
      align-items: center;
      justify-content: center;
      padding: 0.7rem 1.15rem;
      border-radius: 10px;
      text-decoration: none;
      font-weight: 600;
      font-size: 0.95rem;
      border: 1px solid transparent;
      cursor: pointer;
    }}
    .btn-primary {{
      background: var(--cyan);
      color: #061316;
    }}
    .btn-secondary {{
      background: transparent;
      border-color: var(--cyan);
      color: var(--cyan);
    }}
    .source-box {{
      display: flex;
      gap: 0.5rem;
      align-items: stretch;
      margin: 0.5rem 0 1.5rem;
    }}
    .source-box input {{
      flex: 1;
      min-width: 0;
      padding: 0.6rem 0.75rem;
      border-radius: 8px;
      border: 1px solid var(--border);
      background: var(--bg);
      color: var(--green);
      font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
      font-size: 0.85rem;
    }}
    .copy-btn {{
      padding: 0.6rem 0.95rem;
      border-radius: 8px;
      border: 1px solid var(--border);
      background: #21262D;
      color: var(--text);
      font-weight: 600;
      cursor: pointer;
      white-space: nowrap;
    }}
    .note {{
      border-top: 1px solid var(--border);
      padding-top: 1rem;
      margin-top: 1rem;
      font-size: 0.88rem;
      color: var(--muted);
    }}
    a {{ color: var(--cyan); }}
    label {{
      display: block;
      font-size: 0.8rem;
      text-transform: uppercase;
      letter-spacing: 0.06em;
      color: var(--muted);
      font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
    }}
  </style>
</head>
<body>
  <main>
    <div class="hero">
      <img src="icon.png" alt="DuoShell app icon">
      <div>
        <h1>DuoShell</h1>
        <p class="subtitle">Cyberdeck split-thumb SSH client for iPad &amp; iPhone</p>
      </div>
    </div>

    {status_html}

    <div class="actions">
      <a class="btn btn-primary" href="{sidestore_href}">Add to SideStore</a>
      <a class="btn btn-secondary" href="{altstore_href}">Add to AltStore</a>
    </div>

    <label for="source-url">Source JSON URL</label>
    <div class="source-box">
      <input id="source-url" type="text" readonly value="{escaped_source_url}">
      <button class="copy-btn" type="button" id="copy-btn">Copy</button>
    </div>

    <div class="note">
      <p>The published iOS/iPadOS <code>.ipa</code> is an <strong>unsigned</strong> physical-device (<code>arm64</code>) build signed locally by SideStore, AltStore, Sideloadly, TrollStore, or your own Apple Developer certificate. Free Apple IDs require re-signing every 7 days.</p>
      <p>Android APK downloads, SHA-256 checksums, and full release notes are available on <a href="{releases_url}">GitHub Releases ({escaped_repo})</a>.</p>
    </div>
  </main>
  <script>
    (function () {{
      var btn = document.getElementById("copy-btn");
      var input = document.getElementById("source-url");
      if (!btn || !input) return;
      btn.addEventListener("click", function () {{
        var val = input.value;
        var done = function () {{
          btn.textContent = "Copied";
          window.setTimeout(function () {{ btn.textContent = "Copy"; }}, 1800);
        }};
        if (navigator.clipboard && navigator.clipboard.writeText) {{
          navigator.clipboard.writeText(val).then(done).catch(function () {{
            input.select();
            document.execCommand("copy");
            done();
          }});
        }} else {{
          input.select();
          document.execCommand("copy");
          done();
        }}
      }});
    }})();
  </script>
</body>
</html>
"""


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Generate AltStore/SideStore source JSON and landing page from GitHub Releases metadata."
    )
    parser.add_argument("--repo", required=True, help="GitHub repository in owner/repo format.")
    parser.add_argument(
        "--releases-json",
        required=True,
        help="Path to GitHub Releases API JSON file, or '-' to read from stdin.",
    )
    parser.add_argument("--output-dir", required=True, help="Directory to write generated Pages assets.")
    parser.add_argument(
        "--source-base-url",
        default="",
        help="Override base URL hosting altstore-source.json and icon.png (default: https://<owner>.github.io/<repo>).",
    )
    parser.add_argument(
        "--info-plist",
        default="iosApp/DuoShellIOS/Info.plist",
        help="Path to iOS Info.plist.",
    )
    parser.add_argument(
        "--project-yml",
        default="iosApp/project.yml",
        help="Path to XcodeGen project.yml.",
    )
    parser.add_argument(
        "--icon-path",
        default="iosApp/DuoShellIOS/Assets.xcassets/AppIcon.appiconset/AppIcon-1024.png",
        help="Path to 1024x1024 AppIcon PNG.",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)

    repo = args.repo.strip()
    if not REPO_RE.match(repo):
        fail(f"Invalid --repo '{repo}'. Expected owner/repo.")
    owner, repo_name = repo.split("/", 1)

    if args.source_base_url.strip():
        source_base_url = args.source_base_url.strip().rstrip("/")
    else:
        source_base_url = f"https://{owner.lower()}.github.io/{repo_name}"

    icon_path = pathlib.Path(args.icon_path)
    if not icon_path.is_file():
        fail(f"App icon not found: {icon_path}")

    privacy_permissions = load_privacy_permissions(pathlib.Path(args.info_plist))
    bundle_id, min_os = load_project_metadata(pathlib.Path(args.project_yml))

    if args.releases_json == "-":
        raw_text = sys.stdin.read()
    else:
        releases_path = pathlib.Path(args.releases_json)
        if not releases_path.is_file():
            fail(f"Releases JSON file not found: {releases_path}")
        raw_text = releases_path.read_text(encoding="utf-8")

    try:
        parsed_json = json.loads(raw_text)
    except json.JSONDecodeError as exc:
        fail(f"Failed to parse releases JSON: {exc}")

    releases = flatten_releases(parsed_json)
    versions, news = build_versions_and_news(releases, bundle_id, min_os)
    source_doc = build_source_document(
        repo=repo,
        source_base_url=source_base_url,
        bundle_id=bundle_id,
        privacy_permissions=privacy_permissions,
        versions=versions,
        news=news,
    )

    output_dir = pathlib.Path(args.output_dir)
    output_dir.mkdir(parents=True, exist_ok=True)

    (output_dir / "altstore-source.json").write_text(
        json.dumps(source_doc, indent=2, ensure_ascii=False) + "\n",
        encoding="utf-8",
    )
    shutil.copyfile(icon_path, output_dir / "icon.png")
    (output_dir / ".nojekyll").write_text("", encoding="utf-8")
    (output_dir / "index.html").write_text(
        render_landing_page(
            repo=repo,
            source_url=source_doc["sourceURL"],
            latest_version=versions[0] if versions else None,
        ),
        encoding="utf-8",
    )

    latest_label = versions[0]["version"] if versions else "none"
    print(
        f"Generated AltStore/SideStore source in {output_dir} "
        f"(bundle={bundle_id}, versions={len(versions)}, latest={latest_label}, "
        f"sourceURL={source_doc['sourceURL']})"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
