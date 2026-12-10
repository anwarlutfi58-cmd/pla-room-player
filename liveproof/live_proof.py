#!/usr/bin/env python3
"""Live proof (jalur yang sama dengan aplikasi): pencarian Invidious
untuk kata cari contoh request TikTok, mis. dari komentar "!req Separuh Aku".
Mengambil daftar instance dinamis dari api.invidious.io seperti aplikasi,
lalu mencari dan memeriksa aliran audio hasil pertama."""
import json, urllib.request, urllib.parse, sys

UA = {"User-Agent": "PLA Room Player"}

def get(url, timeout=25):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.status, r.headers.get_content_type(), r.read()

def instances():
    _, _, body = get("https://api.invidious.io/instances.json")
    out = []
    for _name, info in json.loads(body):
        if info.get("type") == "https" and info.get("api"):
            out.append(info["uri"].rstrip("/"))
    return out

def main():
    query = sys.argv[1] if len(sys.argv) > 1 else "Separuh Aku"
    tried = []
    for base in instances()[:12]:
        try:
            url = f"{base}/api/v1/search?q={urllib.parse.quote(query)}&type=video"
            _, _, body = get(url)
            results = [o for o in json.loads(body) if o.get("type") == "video"]
            if not results:
                tried.append(f"{base}: kosong"); continue
            first = results[0]
            print(f"SEARCH_OK via {base}: {len(results)} hasil")
            print(f"FIRST: {first.get('title')} - {first.get('author')} - {first.get('lengthSeconds')} dtk - id {first.get('videoId')}")
            # audio stream check for the first result
            vid = first.get("videoId")
            _, _, vbody = get(f"{base}/api/v1/videos/{vid}?fields=adaptiveFormats")
            fmts = [f for f in json.loads(vbody).get("adaptiveFormats", []) if f.get("type","").startswith("audio")]
            print(f"AUDIO_FORMATS: {len(fmts)}")
            if fmts:
                best = max(fmts, key=lambda f: f.get("bitrate", 0))
                print(f"BEST_AUDIO: {best.get('type')} bitrate {best.get('bitrate')}")
            print("LIVE_PROOF=PASS")
            return 0
        except Exception as e:
            tried.append(f"{base}: {type(e).__name__} {e}")
    print("LIVE_PROOF=FAIL")
    print("\n".join(tried))
    return 1

sys.exit(main())
