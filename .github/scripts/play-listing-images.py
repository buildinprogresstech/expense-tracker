# Changing this file? Update docs/pipeline.md in the same PR (AGENTS.md, Rule 11).
"""Uploads the Play listing images in <dir> that differ from what is on Google Play (ADR 0027, ADR 0028).

Runs from release.yml (on tags, environment Prod) and from play-listing.yml (on main, environment Listing).
Opens a Play edit, compares each image type's SHA-256 with the files, replaces only the changed types (feature
graphic, icon, phone screenshots; language en-US) and commits. The commit sends them for review; Managed publishing
holds them after approval until the owner presses Publish. It refuses to run unless PLAY_MANAGED_PUBLISHING is "on"
(the owner's statement that Managed publishing is on), and commits with changesInReviewBehavior=ERROR_IF_IN_REVIEW so
it never cancels a review in progress. If nothing changed the edit is deleted. It never touches listing text. Needs
PLAY_SERVICE_ACCOUNT_JSON in the environment; never prints it or a token.

Usage: play-listing-images.py <dir>
"""
import hashlib
import json
import os
import sys

PKG = "io.github.buildinprogresstech.expenses"
LANG = "en-US"
BASE = f"https://androidpublisher.googleapis.com/androidpublisher/v3/applications/{PKG}"
UPLOAD = f"https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/{PKG}"
TYPES = {
    "featureGraphic": ["feature-1024x500.png"],
    "icon": ["icon-512.png"],
    "phoneScreenshots": [f"screenshot-{i}.png" for i in range(1, 6)],
}


def fail(msg):
    print(msg, file=sys.stderr)
    sys.exit(1)


def main():
    if len(sys.argv) != 2:
        fail("Usage: play-listing-images.py <dir>")
    folder = sys.argv[1]
    raw = os.environ.get("PLAY_SERVICE_ACCOUNT_JSON", "")
    if not raw:
        fail("PLAY_SERVICE_ACCOUNT_JSON is not set.")
    if os.environ.get("PLAY_MANAGED_PUBLISHING", "") != "on":
        fail("PLAY_MANAGED_PUBLISHING isn't \"on\". Without Managed publishing, uploaded images go live once Google approves them. "
             "Turn on Managed publishing in Play Console, set the variable PLAY_MANAGED_PUBLISHING=on in this job's environment (Prod for tags, Listing for main), then re-run this job.")
    missing = [f for names in TYPES.values() for f in names if not os.path.isfile(os.path.join(folder, f))]
    if missing:
        fail("Missing image files in " + folder + ": " + ", ".join(missing))

    from google.auth.transport.requests import AuthorizedSession
    from google.oauth2 import service_account

    creds = service_account.Credentials.from_service_account_info(
        json.loads(raw), scopes=["https://www.googleapis.com/auth/androidpublisher"]
    )
    session = AuthorizedSession(creds)
    edit_id = None

    def call(method, url, **kw):
        r = session.request(method, url, **kw)
        if not r.ok:
            if r.status_code == 403:
                print("Give the service account Manage store presence for Sumslip in Play Console, then re-run this job", file=sys.stderr)
            elif "CHANGES_ALREADY_IN_REVIEW" in r.text:
                print("Play already has changes in review. Wait until that review ends (or cancel it in Publishing overview), then re-run this job.", file=sys.stderr)
            else:
                print(f"{method} {url.split('?')[0].replace('https://androidpublisher.googleapis.com', '')} failed: {r.status_code} {r.text}", file=sys.stderr)
            if edit_id:
                try:
                    session.delete(f"{BASE}/edits/{edit_id}")
                except Exception:
                    pass
            sys.exit(1)
        return r

    edit_id = call("POST", f"{BASE}/edits", json={}).json()["id"]
    changed = []
    for typ, names in TYPES.items():
        url = f"{BASE}/edits/{edit_id}/listings/{LANG}/{typ}"
        remote = [img["sha256"] for img in call("GET", url).json().get("images", [])]
        datas = []
        for n in names:
            with open(os.path.join(folder, n), "rb") as f:
                datas.append(f.read())
        local = [hashlib.sha256(d).hexdigest() for d in datas]
        if remote == local:
            continue
        call("DELETE", url)
        for d in datas:
            call("POST", f"{UPLOAD}/edits/{edit_id}/listings/{LANG}/{typ}?uploadType=media", data=d, headers={"Content-Type": "image/png"})
        changed.append(typ)

    if not changed:
        call("DELETE", f"{BASE}/edits/{edit_id}")
        line = "Listing images unchanged on Play"
    else:
        call("POST", f"{BASE}/edits/{edit_id}:commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW")
        line = "Changed: " + ", ".join(changed) + ". Sent for review; once approved they wait in Play Console → Publishing overview until you press Publish."
    print(line)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as f:
            f.write(line + "\n")


main()
