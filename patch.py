#!/usr/bin/env python3
"""Fixes the web app's TypeScript errors, including a dashboard crash.
python patch_fix.py [path/to/sparehub]   (safe to re-run)"""
import sys
from pathlib import Path

ROOT = Path(sys.argv[1] if len(sys.argv) > 1 else ".").resolve() / "frontend-web/src/pages"
MOB, ADM = "MobileDashboard.tsx", "AdminDashboard.tsx"
EDITS = [
    # used but never imported: crashed the dashboard stats section
    (MOB, "import { ROLE_ADMIN, ROLE_SUPER_MANAGER } from", "import { ROLE_ADMIN, ROLE_SUPER_MANAGER, ROLE_STAFF } from"),
    # forms did not fully reset after saving
    (ADM, "active: true, size: 'medium' });",
          "active: true, size: 'medium', buyEnabled: false, productId: null, minimumQuantity: 1, quantityLocked: false, fixedPrice: null, buttonText: 'Buy Now' });"),
    (ADM, "wholesalerId: '', categoryId: '' });", "wholesalerId: '', categoryId: '', discountPercent: '0' });"),
    (ADM, "    productId: null,\n    minimumQuantity: 1,", "    productId: null as number | null,\n    minimumQuantity: 1,"),
    (ADM, ".map(s => s.trim());\n                      const isChecked", ".map((s: string) => s.trim());\n                      const isChecked"),
]

files, crlf, problems = {}, {}, []
for name, old, new in EDITS:
    if name not in files:
        raw = (ROOT / name).read_bytes().decode("utf-8")
        crlf[name] = "\r\n" in raw
        files[name] = raw.replace("\r\n", "\n")
    if new in files[name]:
        continue
    if old not in files[name]:
        problems.append(f"{name}: {old.strip()[:50]!r}")
    files[name] = files[name].replace(old, new)
if problems:
    sys.exit("Nothing was changed. These did not match:\n  " + "\n  ".join(problems))
for name, text in files.items():
    data = (text.replace("\n", "\r\n") if crlf[name] else text).encode("utf-8")
    path = ROOT / name
    if path.read_bytes() != data:
        backup = path.with_suffix(".tsx.bak")
        if not backup.exists():
            backup.write_bytes(path.read_bytes())
        path.write_bytes(data)
        print("patched", name)
print("Done.")