"""Moves unfinished tasks of past days in data/tasks.json to the next Saturday.

Same rule as the launcher's TaskRollover, run by .github/workflows/task-rollover.yml every
morning so it happens even when the tablet does not sync: a to-do day ends at 4 a.m. Korean
time, open tasks dated from SINCE up to before today go to the first Saturday after their
day (or the coming Saturday when that one is already past) and get a new updatedAt.
Only the date and updatedAt of those lines change, so the file keeps the launcher's format.
Prints the moved tasks; exit code 0 either way.
"""
import datetime
import json
import re
import sys

KST = datetime.timezone(datetime.timedelta(hours=9))
DAY_START_HOUR = 4
SINCE = "2026-12-21"  # older leftovers stay where they are, like the launcher's rule
SATURDAY = 5  # date.weekday()


def today(now):
    return (now.astimezone(KST) - datetime.timedelta(hours=DAY_START_HOUR)).date()


def saturday_after(day, today_):
    nxt = day + datetime.timedelta(days=(SATURDAY - day.weekday() - 1) % 7 + 1)
    if nxt >= today_:
        return nxt
    return today_ + datetime.timedelta(days=(SATURDAY - today_.weekday()) % 7)


def main(path, now):
    text = open(path, encoding="utf-8").read()
    data = json.loads(text)
    today_ = today(now)
    stamp = now.astimezone(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.") + f"{now.microsecond // 1000:03d}Z"
    lines = text.split("\n")
    moved = []
    for task in data["tasks"]:
        if task.get("done") or task.get("deleted"):
            continue
        try:
            day = datetime.date.fromisoformat(task["date"])
        except (KeyError, ValueError):
            continue
        if task["date"] < SINCE or day >= today_:
            continue
        target = saturday_after(day, today_).isoformat()
        marker = '"id": ' + json.dumps(task["id"], ensure_ascii=False) + ","
        found = [i for i, line in enumerate(lines) if marker in line]
        if len(found) != 1:
            sys.exit(f"task {task['id']}: expected one line, found {len(found)}")
        i = found[0]
        line = re.sub(r'"date": "[^"]*"', f'"date": "{target}"', lines[i], count=1)
        head, sep, tail = line.rpartition('"updatedAt": "')
        lines[i] = head + sep + stamp + tail[tail.index('"'):]
        moved.append((task["date"], target, task["title"]))
    if not moved:
        print("nothing to move")
        return
    for i, line in enumerate(lines):
        if line.startswith('  "updatedAt": '):
            lines[i] = f'  "updatedAt": "{stamp}",'
            break
    out = "\n".join(lines)
    after = json.loads(out)  # still valid, same tasks, only those dates changed
    assert [t["id"] for t in after["tasks"]] == [t["id"] for t in data["tasks"]]
    open(path, "w", encoding="utf-8").write(out)
    for old, new, title in moved:
        print(f"{old} -> {new}  {title}")


if __name__ == "__main__":
    when = datetime.datetime.fromisoformat(sys.argv[2]) if len(sys.argv) > 2 else datetime.datetime.now(datetime.timezone.utc)
    main(sys.argv[1] if len(sys.argv) > 1 else "data/tasks.json", when)
