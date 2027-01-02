#!/usr/bin/env python3
import argparse
import base64
import json
import os
import re
import subprocess
import urllib.request
import xml.etree.ElementTree as ET
import zipfile

CATALOG_PATH = "docs/signatures.json"

AOSP_KEYS = [
    ("testkey", "AOSP Test Key", "Default AOSP development signing key"),
    ("platform", "AOSP Platform", "AOSP system/platform signing key"),
    ("media", "AOSP Media", "AOSP media provider signing key"),
    ("shared", "AOSP Shared", "AOSP shared contacts/home signing key"),
    ("networkstack", "AOSP NetworkStack", "AOSP network stack signing key"),
]

MICROG_SIGNATURE_XML_URL = (
    "https://raw.githubusercontent.com/microg/GmsCore/master/"
    "fake-signature/src/main/res/values/signature.xml"
)


def fetch_text(url: str) -> str:
    req = urllib.request.Request(url, headers={"User-Agent": "spoof-manager-catalog"})
    with urllib.request.urlopen(req, timeout=20) as resp:
        return resp.read().decode("utf-8")


def pem_to_der_hex(pem_text: str) -> str:
    m = re.search(
        r"-----BEGIN CERTIFICATE-----(.+?)-----END CERTIFICATE-----",
        pem_text,
        re.S,
    )
    if not m:
        raise ValueError("No PEM certificate block found")
    der = base64.b64decode(re.sub(r"\s+", "", m.group(1)))
    return der.hex()


def fetch_aosp_entries() -> list[dict]:
    entries = []
    for key_id, name, desc in AOSP_KEYS:
        url = (
            f"https://android.googlesource.com/platform/build/+/refs/heads/main/"
            f"target/product/security/{key_id}.x509.pem?format=TEXT"
        )
        try:
            pem = base64.b64decode(fetch_text(url)).decode("utf-8")
            entries.append(
                {
                    "vendor": "AOSP",
                    "name": name,
                    "description": desc,
                    "hex": pem_to_der_hex(pem),
                }
            )
            print(f"[OK] AOSP {key_id}")
        except Exception as e:
            print(f"[WARN] AOSP {key_id}: {e}")
    return entries


def fetch_google_entries() -> list[dict]:
    entries = []
    try:
        xml_text = fetch_text(MICROG_SIGNATURE_XML_URL)
        root = ET.fromstring(xml_text)
        strings = {
            elem.attrib.get("name"): re.sub(r"\s+", "", elem.text or "")
            for elem in root.findall("string")
        }

        fake_sig = strings.get("fake_signature", "")
        if re.fullmatch(r"3082[0-9a-fA-F]{300,}", fake_sig):
            entries.append(
                {
                    "vendor": "Google",
                    "name": "Google Play Services / Store",
                    "description": "Official Google GMS & Vending signature (via microG)",
                    "hex": fake_sig.lower(),
                }
            )
            print("[OK] Google GMS signature (fake_signature)")

        real_sig = strings.get("real_signature", "")
        if re.fullmatch(r"3082[0-9a-fA-F]{300,}", real_sig):
            entries.append(
                {
                    "vendor": "microG",
                    "name": "microG Official Release",
                    "description": "Upstream microG GmsCore release signature",
                    "hex": real_sig.lower(),
                }
            )
            print("[OK] microG official signature (real_signature)")
    except Exception as e:
        print(f"[WARN] Google/microG fetch failed: {e}")
    return entries


def extract_hex_from_apk(apk_path: str) -> str:
    with zipfile.ZipFile(apk_path, "r") as zf:
        sig_files = [
            n
            for n in zf.namelist()
            if n.startswith("META-INF/")
            and n.upper().endswith((".RSA", ".DSA", ".EC"))
        ]
        if not sig_files:
            raise RuntimeError(
                "No v1 META-INF/*.RSA cert found (for v2/v3-only APK copy hex via Installed apps tab or apksigner)"
            )
        pkcs7_der = zf.read(sig_files[0])

    proc = subprocess.run(
        ["openssl", "pkcs7", "-inform", "DER", "-print_certs"],
        input=pkcs7_der,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        check=True,
    )
    return pem_to_der_hex(proc.stdout.decode("utf-8"))


def load_catalog() -> list[dict]:
    if not os.path.exists(CATALOG_PATH):
        return []
    with open(CATALOG_PATH, "r", encoding="utf-8") as f:
        data = json.load(f)
    return data if isinstance(data, list) else data.get("signatures", [])


def save_catalog(entries: list[dict]) -> None:
    os.makedirs(os.path.dirname(CATALOG_PATH), exist_ok=True)
    with open(CATALOG_PATH, "w", encoding="utf-8") as f:
        json.dump({"signatures": entries}, f, indent=2, ensure_ascii=False)
        f.write("\n")


def upsert(entries: list[dict], new_items: list[dict]) -> list[dict]:
    by_key = {(e["vendor"], e["name"]): e for e in entries}
    for item in new_items:
        by_key[(item["vendor"], item["name"])] = item
    return sorted(by_key.values(), key=lambda x: (x["vendor"].lower(), x["name"].lower()))


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--fetch-upstream", action="store_true", help="Fetch AOSP & Google signatures")
    parser.add_argument("--add-apk", help="Path to APK to extract signature from")
    parser.add_argument("--add-hex", help="Raw DER hex string to add")
    parser.add_argument("--vendor", help="Vendor name (e.g. Samsung, Xiaomi, Google)")
    parser.add_argument("--name", help="Preset name")
    parser.add_argument("--desc", default="", help="Optional description")
    args = parser.parse_args()

    entries = load_catalog()
    added = []

    if args.fetch_upstream or (not args.add_apk and not args.add_hex):
        added.extend(fetch_aosp_entries())
        added.extend(fetch_google_entries())

    if args.add_apk:
        if not args.vendor or not args.name:
            raise SystemExit("--vendor and --name are required with --add-apk")
        added.append(
            {
                "vendor": args.vendor,
                "name": args.name,
                "description": args.desc,
                "hex": extract_hex_from_apk(args.add_apk),
            }
        )

    if args.add_hex:
        if not args.vendor or not args.name:
            raise SystemExit("--vendor and --name are required with --add-hex")
        added.append(
            {
                "vendor": args.vendor,
                "name": args.name,
                "description": args.desc,
                "hex": re.sub(r"[^0-9a-fA-F]", "", args.add_hex).lower(),
            }
        )

    merged = upsert(entries, added)
    save_catalog(merged)
    print(f"Saved {len(merged)} signature(s) to {CATALOG_PATH}")


if __name__ == "__main__":
    main()
