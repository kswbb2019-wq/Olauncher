"""Applies plan changes written by any AI (ChatGPT, Gemini, Claude) to data/tasks.json.

A change file in data/inbox/ holds {"changes": [{"op": ...}, ...]}; PLANNER.md lists the operations.
All changes of a file apply or none do. Afterwards the touched weekdays are laid out in the study
periods of data/planner.json, and data/plan.md (what an AI reads first) is written again.

  planner.py           apply data/inbox/*, then write data/plan.md
"""
import copy
import datetime as dt
import glob
import json
import os
import re
import sys

KST = dt.timezone(dt.timedelta(hours=9))
KEYS = ["id", "date", "time", "title", "note", "tag", "done", "deleted", "updatedAt"]
DAYS = "월화수목금토일"
TASKS, CONFIG, PLAN, INBOX = "data/tasks.json", "data/planner.json", "data/plan.md", "data/inbox"
LABEL = re.compile(r"^(?:(?:\d~)?\d교시(?:~자율학습)?|자율학습)(?: \d+회)?(?:, (?:(?:\d~)?\d교시|자율학습) \d+회)*\. ")
SETTINGS = {"part2": (0.5, 30), "part3": (1, 60), "set": (10, 90)}


class Refused(Exception):
    """The change file cannot be applied; the message goes to plan.md."""


def day(text, today=None):
    if today and str(text).strip() in ("오늘", "today", "내일", "tomorrow"):
        return today + dt.timedelta(str(text).strip() in ("내일", "tomorrow"))
    try:
        return dt.date.fromisoformat(str(text))
    except ValueError:
        raise Refused(f"날짜는 2027-01-05 형식이나 오늘, 내일이어야 합니다: {text}")


class Planner:
    def __init__(self, tasks, config, today=None):
        self.tasks, self.cfg, self.today = tasks, config, today
        self.log, self.warn = [], []
        self.seq = {t["id"]: i for i, t in enumerate(tasks)}  # order inside a day

    # ---- facts about a task ----
    def live(self):
        return [t for t in self.tasks if not t["deleted"]]

    def open(self):
        return [t for t in self.live() if not t["done"]]

    @staticmethod
    def is_math(t):
        return t["title"].startswith("수학")

    @staticmethod
    def is_korean(t):
        return t["title"].startswith("국어")

    def minutes(self, t):
        x, m = t["title"], self.cfg["minutes"]
        found = re.search(r"화작·언매 (\d+)회", x)
        if found:
            return int(found[1]) * m["set"]
        found = re.search(r"\((\d+)문항\)", x)
        if found and "PART" in (t["note"] or ""):
            return int(found[1]) * m["part3" if "PART 3" in t["note"] else "part2"]
        found = re.search(r"(?:(\d+)시간)? ?(?:(\d+)분)?\)", x) if "(" in x else None
        if found and (found[1] or found[2]):
            return int(found[1] or 0) * 60 + int(found[2] or 0)
        found = re.search(r"(?:(\d+)시간)? ?(\d+)분|(\d+)시간", x)
        return int(found[1] or found[3] or 0) * 60 + int(found[2] or 0) if found else 0

    def managed(self, t):
        """Study tasks get a period; an appointment with its own time keeps it."""
        return self.is_korean(t) or self.is_math(t) or self.minutes(t) > 0

    def studies(self, d):
        return d.weekday() != 6 and d.isoformat() not in self.cfg["off"]

    def next_day(self, d, weekdays=False):
        while not self.studies(d) or (weekdays and d.weekday() > 4):
            d += dt.timedelta(1)
        return d

    def load(self, d):
        return sum(self.minutes(t) for t in self.open() if t["date"] == d.isoformat())

    def cap(self, d, kind):
        if d.weekday() == 5:
            return self.cfg["saturday"][kind]
        # A mock exam starts with a period, so the minutes before it may stay unused
        mock = any(t["date"] == d.isoformat() and "모의고사·" in t["title"] for t in self.open())
        return self.cfg["weekday"][kind] - (45 if mock else 0)

    # ---- changes ----
    def find(self, c):
        hits = [t for t in self.live() if t["id"] == c.get("id")]
        if not hits:
            raise Refused(f"없는 id입니다: {c.get('id')}")
        return hits[0]

    def put(self, t, d):
        """Moves a task to day d, before that day's closing items."""
        t["date"] = d.isoformat()
        t["note"] = LABEL.sub("", t["note"] or "")
        if self.managed(t):
            t["time"] = None
        same = [o for o in self.live() if o["date"] == t["date"] and o is not t]
        closing = [self.seq[o["id"]] for o in same if re.search("고어 어휘|점검|다음 주 준비|영역별 시간", o["title"])]
        if closing and self.is_korean(t):
            self.seq[t["id"]] = min(closing) - 0.5
        else:
            self.seq[t["id"]] = max([self.seq[o["id"]] for o in same], default=0) + 0.5
        order = sorted(self.tasks, key=lambda o: self.seq[o["id"]])
        self.seq = {o["id"]: i for i, o in enumerate(order)}

    def new(self, d, title, note="", tag="", time=None):
        base, n = f"{d}-ai", 1
        while f"{base}-{n:02d}" in self.seq:
            n += 1
        t = dict(id=f"{base}-{n:02d}", date=d.isoformat(), time=time, title=title, note=note, tag=tag,
                 done=False, deleted=False, updatedAt="")
        self.tasks.append(t)
        self.seq[t["id"]] = len(self.seq)
        self.put(t, d)
        if time and not self.managed(t):
            t["time"] = time
        return t

    def study_day(self, text):
        d = day(text, self.today)
        if not self.studies(d):
            raise Refused(f"{d} ({DAYS[d.weekday()]})은 비워 두는 날입니다")
        return d

    def apply(self, c):
        op = c.get("op")
        if op == "check":
            self.log.append("연결 확인. 바꾼 것은 없습니다")
        elif op == "move":
            t, d = self.find(c), self.study_day(c.get("date"))
            if t["done"]:
                raise Refused(f"이미 끝낸 할 일은 옮기지 않습니다: {t['title']}")
            self.log.append(f"{t['date']} → {d}  {t['title']}")
            self.put(t, d)
        elif op == "add":
            if not str(c.get("title") or "").strip():
                raise Refused("add에는 title이 필요합니다")
            if c.get("time") and not re.fullmatch(r"([01]\d|2[0-3]):[0-5]\d", str(c["time"])):
                raise Refused(f"time은 15:00 형식이어야 합니다: {c['time']}")
            t = self.new(self.study_day(c.get("date")), c["title"].strip(), c.get("note") or "", c.get("tag") or "", c.get("time"))
            self.log.append(f"추가 {t['date']}  {t['title']}")
        elif op == "edit":
            t = self.find(c)
            known = {k: c[k] for k in ("title", "note", "tag") if k in c}
            if not known or not all(isinstance(v, str) for v in known.values()) or known.get("title") == "":
                raise Refused("edit에는 title, note, tag 가운데 하나가 글자로 필요합니다")
            self.log.append(f"수정 {t['date']}  {t['title']}" + (f" → {known['title']}" if "title" in known else ""))
            t.update(known)
        elif op in ("delete", "done", "undone"):
            t = self.find(c)
            t["deleted" if op == "delete" else "done"] = op != "undone"
            self.log.append({"delete": "삭제", "done": "완료", "undone": "완료 취소"}[op] + f" {t['date']}  {t['title']}")
        elif op == "setting":
            key, value = c.get("key"), c.get("value")
            if key not in SETTINGS or not isinstance(value, (int, float)) or not SETTINGS[key][0] <= value <= SETTINGS[key][1]:
                raise Refused(f"setting은 part2, part3, set 가운데 하나와 분 단위 숫자여야 합니다: {key} {value}")
            self.cfg["minutes"][key] = value
            if key != "set":
                for t in self.open():
                    if f"PART {key[-1]}" in (t["note"] or ""):
                        t["note"] = re.sub(r"약 \d+분", f"약 {max(5, int(self.minutes(t) / 5 + 0.5) * 5)}분", t["note"], count=1)
            self.log.append(f"예상 시간 {key} = {value}분")
        elif op == "replan":
            self.replan(self.next_day(day(c.get("from"), self.today)))
        else:
            raise Refused(f"모르는 op입니다: {op}")

    # ---- "start again from this day" ----
    def replan(self, start):
        end = max([day(t["date"]) for t in self.open()] + [start + dt.timedelta(13)])
        shifted = self.shift_math(start)
        missed = [t for t in self.open() if not self.is_math(t) and self.managed(t)
                  and (day(t["date"]) < start or (day(t["date"]).weekday() == 5 and t["time"]))]
        pool = []
        for t in missed:
            if t["tag"] == "점검" or "점검" in t["title"]:
                self.to_saturday(t, start)
            else:
                t["date"] = "9999-12-31"  # off the calendar while the others find a place
                pool += self.pieces(t, start)
        # Too much for the days planned so far: use later ones as well
        span = lambda: [d for d in (start + dt.timedelta(i) for i in range((end - start).days + 1)) if self.studies(d)]
        while sum(self.load(d) for d in span()) + sum(map(self.minutes, pool)) > 0.95 * sum(self.cap(d, "soft") for d in span()):
            end += dt.timedelta(1)
        for t in sorted(pool, key=lambda t: ("학원 과제" not in t["title"], -self.minutes(t))):
            if "학원 과제" in t["title"]:
                self.put(t, start)
            else:
                self.put(t, self.best_day(self.minutes(t), start, end))
                t["tag"] = "보충"
        self.thin_out(start, end)
        last = max((t["date"] for t in self.open() if self.is_math(t)), default=None)
        self.log.append(f"{start}부터 다시 배치. 밀린 국어 등 {len(missed)}개를 나눠 넣고 수학 {shifted}개를 뒤로 옮김"
                        + (f". 수학은 {last}에 끝남" if last else ""))

    def shift_math(self, start):
        moved = 0
        for subject in ("대수", "미적분"):
            own = [t for t in self.live() if t["title"].startswith(f"수학 {subject} ") and re.search("기출|변형", t["title"])]
            partner = {t["title"]: t for t in own}
            firsts = sorted((t for t in own if "기출" in t["title"] and not t["done"]), key=lambda t: (t["date"], self.seq[t["id"]]))
            free, seen = start, {}
            for t in firsts:
                was = t["date"]
                if was in seen and day(was) >= start and day(was).weekday() < 5:  # planned together (Saturdays only collect late ones)
                    new = seen[was]
                else:
                    new = self.next_day(max(day(was), free), weekdays=True)
                    seen[was] = new
                    free = new + dt.timedelta(1)
                if new.isoformat() != was:
                    self.put(t, new)
                    moved += 1
                after = partner.get(t["title"].replace("기출", "변형"))
                if after and not after["done"]:
                    nxt = self.next_day(new + dt.timedelta(1)).isoformat()
                    if after["date"] != nxt:
                        self.put(after, day(nxt))
                        moved += 1
            for t in own:
                if "변형" in t["title"] and not t["done"] and day(t["date"]) < start:
                    self.put(t, start)
                    moved += 1
        for t in self.open():
            if t["title"].startswith("수학 틀린 문항"):
                if day(t["date"]) < start:
                    self.to_saturday(t, start)
                if moved:
                    t["note"] = "이번 주와 2주 전에 푼 DAY에서 틀린 문항을 다시 풀기. 기출편과 변형편의 같은 번호를 비교하기"
        return moved

    def to_saturday(self, t, start):
        d = start
        while d.weekday() != 5 or not self.studies(d):
            d += dt.timedelta(1)
        if any(o["title"] == t["title"] and o["date"] == d.isoformat() for o in self.open() if o is not t):
            t["deleted"] = True  # that Saturday already has the same check
        else:
            self.put(t, d)

    def pieces(self, t, d):
        """Long sets and readings are spread as units of two."""
        unit = self.cfg["minutes"]["set"]
        sets = re.fullmatch(r"국어 화작·언매 (\d+)회 \(.*\)", t["title"])
        reads = re.fullmatch(r"국어 독서 (\d+)지문 \(\d+분\)", t["title"])
        if not (sets or reads) or int((sets or reads)[1]) <= 2:
            return [t]
        n, out = int((sets or reads)[1]), []
        name = (lambda k: f"국어 화작·언매 {k}회 (약 {self.hours(k * unit)})") if sets else (lambda k: f"국어 독서 {k}지문 ({k * 30}분)")
        while n:
            k = min(2, n)
            n -= k
            if out:
                out.append(self.new(d, name(k), LABEL.sub("", t["note"] or ""), t["tag"]))
                out[-1]["date"] = "9999-12-31"
            else:
                t["title"] = name(k)
                out.append(t)
        return out

    @staticmethod
    def hours(m):
        m = int(m / 10 + 0.5) * 10
        return " ".join(p for p in (f"{m // 60}시간" if m >= 60 else "", f"{m % 60}분" if m % 60 else "") if p)

    def best_day(self, m, start, end, skip=None):
        days = [d for d in (start + dt.timedelta(i) for i in range((end - start).days + 1)) if self.studies(d) and d != skip]
        near = [d for d in days if (d - start).days <= 13]
        for group in (near, days):
            fits = [d for d in group if self.load(d) + m <= self.cap(d, "soft")]
            if fits:
                return min(fits, key=lambda d: (self.load(d), d))
        return min(days, key=lambda d: (self.load(d) - self.cap(d, "hard"), d))

    def thin_out(self, start, end):
        """Days over the limit give away extras first, then one set at a time."""
        unit = self.cfg["minutes"]["set"]
        d = start
        while d <= end:
            for _ in range(20):
                if not self.studies(d) or self.load(d) <= self.cap(d, "hard"):
                    break
                own = [t for t in self.open() if t["date"] == d.isoformat() and self.is_korean(t) and self.minutes(t)
                       and not re.search("모의고사|점검|학원 과제|고어", t["title"])]
                extra = sorted((t for t in own if t["tag"] == "보충"), key=self.minutes)
                sets = [t for t in own if re.search(r"화작·언매 ([3-9]|\d\d)회", t["title"])]
                if extra:
                    t = extra[0]
                elif sets:
                    n = int(re.search(r"(\d+)회", sets[0]["title"])[1])
                    sets[0]["title"] = f"국어 화작·언매 {n - 1}회 (약 {self.hours((n - 1) * unit)})"
                    t = self.new(d, f"국어 화작·언매 1회 (약 {self.hours(unit)})", LABEL.sub("", sets[0]["note"] or ""), "보충")
                else:
                    rest = [t for t in own if re.search("문학|독서|문법", t["title"])]
                    mocks = [t for t in self.open() if t["date"] == d.isoformat() and "모의고사·" in t["title"]]
                    rest = rest or mocks[1:]
                    if not rest:
                        break
                    t = rest[-1]
                to = self.best_day(self.minutes(t), start, end, skip=d)
                if self.load(to) + self.minutes(t) > self.cap(to, "hard"):
                    break
                self.put(t, to)
            d += dt.timedelta(1)

    # ---- periods ----
    def arrange(self, d):
        own = [t for t in self.open() if t["date"] == d.isoformat() and self.managed(t)]
        for t in own:
            t["note"] = LABEL.sub("", t["note"] or "")
            if d.weekday() > 4:
                t["time"] = None
        if d.weekday() > 4:
            return
        per = self.cfg["periods"]
        start = [sum(p[2] for p in per[:i]) for i in range(len(per) + 1)]

        def at(x, end=False):
            for k in range(len(per)):
                if x < start[k + 1] or (end and x <= start[k + 1]):
                    return k
            return len(per) - 1

        def rank(t):
            if self.is_math(t):
                kind = 0 if "변형" in t["title"] else 1 if "기출" in t["title"] else 2
                return (2, kind, "미적분" in t["title"], self.seq[t["id"]])
            return (0 if self.is_korean(t) else 1, 0, 0, self.seq[t["id"]])

        x = 0
        for t in sorted(own, key=rank):
            m, a = self.minutes(t), at(x)
            if m and a < len(per) - 1 and start[a + 1] - x < min(10, m):
                a += 1
            if "모의고사·" in t["title"] and x != start[a] and a < len(per) - 1:
                a += 1
                x = start[a]
            b = max(a, at(x + m, True))
            last = len(per) - 1
            label = per[a][0] if a == b else f"{a + 1}~{b + 1}교시" if b < last else f"{per[a][0]}~자율학습"
            sets = re.search(r"화작·언매 (\d+)회", t["title"])
            if sets and b > a:
                n = int(sets[1])
                upto = [min(n, max(0, int((start[k + 1] - x) // self.cfg["minutes"]["set"]))) for k in range(a, b)] + [n]
                parts = []
                for k, c, q in zip(range(a, b + 1), upto, [0] + upto):
                    if c - q:
                        name = f"{a + 1}~{k + 1}교시" if not parts and a < k < last else per[k][0]
                        parts.append(f"{name} {c - q}회")
                label = ", ".join(parts)
            t["time"] = per[a][1]
            if m:
                t["note"] = f"{label}. {t['note']}"
            x += m
        if x > start[-1]:
            self.warn.append(f"{d} ({DAYS[d.weekday()]}) 예상 {self.hours(x)}: 자율학습까지 써도 넘칩니다")

    def check(self):
        by = {t["title"]: t for t in self.live()}
        for t in self.open():
            d = day(t["date"])
            if not self.studies(d) and self.managed(t):
                self.warn.append(f"{d} ({DAYS[d.weekday()]})은 비우는 날인데 남아 있습니다: {t['title']}")
            if d.weekday() == 5 and t is next(o for o in self.open() if o["date"] == t["date"]) and self.load(d) > self.cap(d, "hard"):
                self.warn.append(f"{d} (토) 예상 {self.hours(self.load(d))}: 하루에 하기 많습니다")
            if self.is_math(t) and "변형" in t["title"]:
                first = by.get(t["title"].replace("변형", "기출"))
                if first and not first["done"] and first["date"] >= t["date"]:
                    self.warn.append(f"변형이 기출보다 먼저입니다: {t['title']}")


# ---- files ----
def write_tasks(tasks, seq, stamp):
    rows = sorted(tasks, key=lambda t: (t["date"], t["time"] or "~", seq[t["id"]]))
    line = lambda t: "    { " + ", ".join(f'"{k}": {json.dumps(t[k], ensure_ascii=False)}' for k in KEYS) + " }"
    body = ",\n".join(line(t) for t in rows)
    return f'{{\n  "version": 1,\n  "updatedAt": "{stamp}",\n  "tasks": [\n{body}\n  ]\n}}\n'


def read_change(text):
    text = text.replace("\u201c", '"').replace("\u201d", '"').replace("\u00a0", " ")
    a, b = text.find("{"), text.rfind("}")
    try:
        changes = json.loads(text[a:b + 1])["changes"]
    except (ValueError, KeyError, TypeError) as e:
        raise Refused(f"JSON을 읽지 못했습니다 ({e}). {{\"changes\": [...]}} 전체를 붙여넣어 주세요")
    if not isinstance(changes, list) or not changes or not all(isinstance(c, dict) for c in changes):
        raise Refused("changes 목록이 비어 있습니다")
    return changes


def plan_md(tasks, config, updated, result):
    p = Planner(tasks, config)
    out = ["# 공부 일정", "", f"할 일 파일의 마지막 변경: {updated.astimezone(KST):%Y-%m-%d %H:%M} (한국 시간)",
           f"예상 시간 기준: 수학 PART 2 한 문항 {config['minutes']['part2']}분, PART 3 한 문항 {config['minutes']['part3']}분, 화작·언매 1회 {config['minutes']['set']}분",
           "", "## 마지막 변경안 결과", "", *result, "", "## 남은 할 일", "", "각 줄은 `id` 제목 (예상 분)"]
    for d in sorted({t["date"] for t in p.open()}):
        own = [t for t in p.open() if t["date"] == d]
        out += ["", f"### {d} ({DAYS[day(d).weekday()]}) 예상 {p.hours(p.load(day(d))) or '0분'}", ""]
        out += [f"- `{t['id']}` {t['time'] + ' ' if t['time'] else ''}{t['title']} ({round(p.minutes(t))})" + (" 보충" if t["tag"] == "보충" else "") for t in own]
    done = [t for t in p.live() if t["done"]]
    stamp = lambda t: dt.datetime.fromisoformat(t["updatedAt"].replace("Z", "+00:00")).astimezone(KST)
    recent = sorted((t for t in done if (updated - stamp(t)).days < 7), key=stamp, reverse=True)[:40]
    out += ["", "## 최근 7일에 끝낸 것", "", "앞의 시각은 완료를 누른 때", ""]
    out += [f"- {stamp(t):%m-%d %H:%M} {t['title']}" for t in recent] or ["- 없음"]
    return "\n".join(out) + "\n"


def run(now):
    raw = open(TASKS, encoding="utf-8").read()
    data = json.loads(raw)
    config = json.load(open(CONFIG, encoding="utf-8"))
    tasks, results = data["tasks"], []
    stamp = now.astimezone(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.") + f"{now.microsecond // 1000:03d}Z"
    for path in sorted(f for f in glob.glob(INBOX + "/*") if os.path.isfile(f)):
        when = f"{now.astimezone(KST):%Y-%m-%d %H:%M}"
        today = now.astimezone(KST).date()
        trial = Planner(copy.deepcopy(tasks), copy.deepcopy(config), today)
        before = {t["id"]: copy.deepcopy(t) for t in tasks}
        try:
            changes = read_change(open(path, encoding="utf-8").read())
            for c in changes:
                trial.apply(c)
            same = lambda t: t["id"] in before and all(before[t["id"]][k] == t[k] for k in ("date", "title", "done", "deleted"))
            touched = {t["date"] for t in trial.tasks if not same(t)} | {before[t["id"]]["date"] for t in trial.tasks if t["id"] in before and not same(t)}
            if any(c.get("op") == "setting" for c in changes):
                touched |= {t["date"] for t in trial.open()}
            for d in sorted(touched):
                if day(d) >= today:
                    trial.arrange(day(d))
            trial.check()
            ids = [t["id"] for t in trial.tasks]
            if len(ids) != len(set(ids)) or not set(before) <= set(ids):
                raise Refused("id가 겹치거나 사라져서 멈췄습니다")
        except Refused as e:
            results = [f"{when} 적용 안 함: {e}"]
        else:
            for t in trial.tasks:
                if t != before.get(t["id"]):
                    t["updatedAt"] = stamp
            changed = sum(t != before.get(t["id"]) for t in trial.tasks)
            tasks, config = trial.tasks, trial.cfg
            if changed:
                raw = write_tasks(tasks, trial.seq, stamp)
                tasks = json.loads(raw)["tasks"]
            results = [f"{when} 적용함 (바뀐 할 일 {changed}개)", "", *(f"- {x}" for x in trial.log), *(f"- 주의: {x}" for x in trial.warn)]
            json_text = json.dumps(config["minutes"], ensure_ascii=False)
            text = open(CONFIG, encoding="utf-8").read()
            open(CONFIG, "w", encoding="utf-8").write(re.sub(r'"minutes": \{[^}]*\}', f'"minutes": {{ {json_text[1:-1]} }}', text, count=1))
        os.remove(path)
        print("\n".join(results))
    open(TASKS, "w", encoding="utf-8").write(raw)
    if not results:  # keep the last report
        old = open(PLAN, encoding="utf-8").read() if os.path.exists(PLAN) else ""
        found = re.search(r"## 마지막 변경안 결과\n\n(.*?)\n\n## 남은 할 일", old, re.S)
        results = found[1].split("\n") if found else ["아직 없음"]
    updated = dt.datetime.fromisoformat(json.loads(raw)["updatedAt"].replace("Z", "+00:00"))
    open(PLAN, "w", encoding="utf-8").write(plan_md(tasks, config, updated, results))


if __name__ == "__main__":
    run(dt.datetime.fromisoformat(sys.argv[1]) if len(sys.argv) > 1 else dt.datetime.now(dt.timezone.utc))
