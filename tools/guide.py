#!/usr/bin/env python3
"""Collects today's and tomorrow's programme guide for the Israeli channels into guide.json.gz.

Output: {"updated": epoch, "channels": {"Kan11.il": [[start, end, title, description], ...]}}
"""
import datetime as dt
import gzip
import json
import sys
import time
import urllib.parse
import urllib.request
from zoneinfo import ZoneInfo

TZ = ZoneInfo("Asia/Jerusalem")
DAYS = 2
UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"

# iptv-org channel id -> id at each source
YES = {
    "Kan11.il": "CH30", "Keshet12.il": "CH34", "Channel13.il": "CH36", "Now14.il": "PT92", "Makan33.il": "CH32",
    "KanEducational.il": "CH57", "KnessetChannel.il": "TV89", "Channel24.il": "TV67", "Channel9.il": "TV50",
    "EconomyChannel.il": "CN32", "i24NEWSHebrew.il": "CN28", "i24NEWSArabic.il": "CN14",
    "i24NEWSEnglishWorld.il": "CN13", "5Sport.il": "PT26", "5Plus.il": "CH54", "5Live.il": "PT62",
    "5Gold.il": "MU03", "5Stars.il": "CH56", "5Sport4K.il": "CH55", "One.il": "TR01", "One2.il": "CH58",
    "OneDoco.il": "CHN2", "OneEdge.il": "CHN3", "ArutzHaYeladim.il": "TVR6", "ArutzHaKochavim.il": "CH19",
    "Junior.il": "TA05", "Baby.il": "TA02", "Yalduti.il": "CN08", "YaldutiSongs.il": "CN09", "Yoyo.il": "CN24",
    "RealityChannel.il": "CH72", "VacationChannel.il": "CH97", "VivaIstanbul.il": "PT60",
    "VivaTelenovelas.il": "TV20", "MusicIL.il": "CH79", "HalaTV.il": "PT63", "Hidabroot.il": "PT30",
}
FREETV = {
    "Channel13.il": "3328044", "Keshet12.il": "3340020", "KnessetChannel.il": "3362990", "Kan11.il": "3370462",
    "KanEducational.il": "3370497", "Now14.il": "3457869",
}


def get(url):
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept-Language": "he-IL"})
    with urllib.request.urlopen(req, timeout=20) as r:
        return json.load(r)


def epoch(s):
    return int(dt.datetime.fromisoformat(s.replace("Z", "+00:00")).timestamp())


def yes(site_id, day):
    data = get(f"https://svc.yes.co.il/api/content/broadcast-schedule/channels/{site_id}"
               f"?date={day.year}-{day.month}-{day.day}&ignorePastItems=false")
    return [(epoch(i["starts"]), epoch(i["ends"]), i.get("title"), i.get("description")) for i in data.get("items", [])]


def freetv(site_id, day):
    start = dt.datetime.combine(day, dt.time(), TZ)
    end = dt.datetime.combine(day + dt.timedelta(days=1), dt.time(), TZ)
    q = urllib.parse.urlencode({
        "liveId[]": site_id, "since": start.strftime("%Y-%m-%dT%H:%M%z"), "till": end.strftime("%Y-%m-%dT%H:%M%z"),
        "lang": "HEB", "platform": "BROWSER"})
    return [(epoch(i["since"]), epoch(i["till"]), i.get("title"), i.get("description") or i.get("lead"))
            for i in get("https://web.freetv.tv/api/products/lives/programmes?" + q)]


def clean(rows):
    """Sorted, without duplicates or overlaps."""
    out = []
    for start, end, title, text in sorted((r for r in rows if r[2] and r[1] > r[0]), key=lambda r: r[0]):
        if out and start < out[-1][1]:
            if start <= out[-1][0]:
                continue
            out[-1][1] = start
        out.append([start, end, " ".join(title.split()), " ".join((text or "").split())])
    return out


def main(path):
    today = dt.datetime.now(TZ).date()
    channels, failures = {}, 0
    for cid in {**YES, **FREETV}:
        for fetch, ids in ((yes, YES), (freetv, FREETV)):
            if cid not in ids:
                continue
            rows = []
            for n in range(DAYS):
                try:
                    rows += fetch(ids[cid], today + dt.timedelta(days=n))
                except Exception as e:  # one broken source must not stop the rest
                    failures += 1
                    print(f"  {cid} {fetch.__name__}: {type(e).__name__} {e}")
                time.sleep(0.3)
            rows = clean(rows)
            if rows:
                channels[cid] = rows
                print(f"{cid}: {len(rows)} from {fetch.__name__}, e.g. {rows[len(rows) // 2][2]}")
                break
        else:
            print(f"{cid}: nothing")
    print(f"{len(channels)} channels, {failures} failed requests")
    if not channels:
        sys.exit("No source answered; keeping the previous guide")
    with gzip.open(path, "wt", encoding="utf-8") as f:
        json.dump({"updated": int(time.time()), "channels": channels}, f, ensure_ascii=False, separators=(",", ":"))


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "guide.json.gz")
