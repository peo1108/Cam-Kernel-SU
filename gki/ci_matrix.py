#!/usr/bin/env python3
"""Prints the job matrix of build-gki.yml from targets.json: one job per kernel, a second one for a
target with "fixes". A series with "release": false has not booted on its device yet: gki/build.sh
--fixed still builds it by hand, but CI does not, so no release carries it."""
import json
import os


def include(targets):
    jobs = []
    for t in targets:
        if t.get("same_kernel_as"):  # comes out of that target's job
            continue
        jobs.append({"id": t["id"], "name": t["id"], "flag": ""})
        if "fixes" in t and t["fixes"].get("release", True):
            jobs.append({"id": t["id"], "name": t["id"] + "-fixed", "flag": "--fixed"})
    return jobs


if __name__ == "__main__":
    with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "targets.json"), encoding="utf-8") as f:
        print(json.dumps(include(json.load(f)["targets"])))
