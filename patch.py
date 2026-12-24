#!/usr/bin/env python3
"""Self-maintenance and usability update. Run after the earlier patches:
python patch_update.py [path/to/sparehub]   (safe to re-run)"""
import re, shutil, sys
from pathlib import Path

ROOT = Path(sys.argv[1] if len(sys.argv) > 1 else ".").resolve()
files, crlf, problems = {}, {}, []
BE = "backend/src/main/java/com/spareparts/inventory/"
WEB = "frontend-web/src/"


def load(rel):
    if rel not in files:
        raw = (ROOT / rel).read_bytes().decode("utf-8")
        crlf[rel] = "\r\n" in raw
        files[rel] = raw.replace("\r\n", "\n")
    return files[rel]


def sub(rel, old, new):
    src = load(rel)
    if new in src:
        return
    if old not in src:
        problems.append(f"{rel}: could not find {old.strip()[:60]!r}")
        return
    files[rel] = src.replace(old, new, 1)


def new_file(rel, text):
    files[rel], crlf[rel] = text, False


# ---- 1. Chat orders now ask for confirmation ----
AG = BE + "service/AgentService.java"
load(AG)
if "PendingOrder" not in files[AG]:
    ask = '''OrderItemDto item = new OrderItemDto();
                                    item.setProductId(p.getId());
                                    item.setProductName(p.getName());
                                    item.setQuantity(Math.max(1, quantity));
                                    OrderRequest req = new OrderRequest();
                                    req.setSellerId(p.getWholesaler().getId());
                                    req.setItems(java.util.List.of(item));
                                    pending.put(userId, new PendingOrder(req, System.currentTimeMillis() + 300_000));
                                    String question = "Confirm order: " + Math.max(1, quantity) + " x " + p.getName()
                                            + " (" + p.getPartNumber() + ")?\\nReply YES to place it or NO to cancel.";
                                    if (user != null) saveChatMessage(user, question, true);
                                    return question;
'''
    files[AG], n = re.subn(r'try \{\s*OrderItemDto item.*?log\.error\("Failed to create invoice.*?\n[ \t]*\}\n',
                           lambda _: ask, files[AG], count=1, flags=re.S)
    if not n:
        problems.append(AG + ": order block not found")
    sub(AG, "    @Transactional\n    public String processQuery(", '''    private record PendingOrder(OrderRequest request, long expires) {}
    private final java.util.Map<Long, PendingOrder> pending = new java.util.concurrent.ConcurrentHashMap<>();

    @Transactional
    public String processQuery(''')
    sub(AG, "        // Step 0.5:", '''        // A reply to "Confirm order?" (any other message drops the pending order)
        PendingOrder waiting = userId == null ? null : pending.remove(userId);
        if (waiting != null && System.currentTimeMillis() < waiting.expires()) {
            String answer = userQuery.trim().toLowerCase().replaceAll("[.!]+$", "");
            String result = null;
            if (answer.matches("yes|y|confirm|ok|हाँ|हां|हो|होय")) {
                var order = orderService.createOrder(waiting.request(), userId);
                result = "Order #" + order.getId() + " placed. Total: ₹" + order.getTotalAmount();
            } else if (answer.matches("no|n|cancel|नहीं|नको")) {
                result = "Order cancelled.";
            }
            if (result != null) {
                if (user != null) saveChatMessage(user, result, true);
                return result;
            }
        }

        // Step 0.5:''')
LA = BE + "service/LocalAssistant.java"
if (ROOT / LA).exists():  # let yes/no replies reach the order step
    sub(LA, '        if (text.isEmpty()) return Optional.of("Type a part name or part number.");\n',
        '        if (text.isEmpty()) return Optional.of("Type a part name or part number.");\n'
        '        if (text.toLowerCase().matches("(yes|y|no|n|ok|confirm|cancel)[.!]*")) return Optional.empty();\n')

# ---- 2. Self-maintenance ----
new_file(BE + "scheduler/MaintenanceJob.java", '''package com.spareparts.inventory.scheduler;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/** Nightly cleanup. Chat history is kept forever unless CHAT_RETENTION_DAYS is set above 0. */
@Component
public class MaintenanceJob {
    private static final Logger log = LoggerFactory.getLogger(MaintenanceJob.class);

    @PersistenceContext
    private EntityManager em;

    @Value("${CHAT_RETENTION_DAYS:0}")
    private int chatDays;

    @Scheduled(cron = "0 30 3 * * *", zone = "Asia/Kolkata")
    @Transactional
    public void cleanUp() {
        int otps = em.createQuery("delete from Otp o where o.expiryTime < :t")
                .setParameter("t", LocalDateTime.now().minusDays(1)).executeUpdate();
        int chats = chatDays <= 0 ? 0 : em.createQuery("delete from ChatMessage m where m.createdAt < :t")
                .setParameter("t", LocalDateTime.now().minusDays(chatDays)).executeUpdate();
        log.info("Cleanup removed {} expired OTPs and {} old chat messages", otps, chats);
    }
}
''')
# /api/test/stats was public
sub(BE + "security/WebSecurityConfig.java", '.requestMatchers("/api/test/**").permitAll()\n', '.requestMatchers("/api/health").permitAll()\n')
sub("render.yaml", "    dockerfilePath: ./Dockerfile\n", "    dockerfilePath: ./Dockerfile\n    healthCheckPath: /api/health\n")

new_file(".github/workflows/ci.yml", '''name: Build check
on: [push, pull_request]
jobs:
  backend:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with: {distribution: temurin, java-version: '17', cache: maven}
      - run: mvn -B -DskipTests package -f backend/pom.xml
  web:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-node@v4
        with: {node-version: '22'}
      - run: npm ci && npm run build
        working-directory: frontend-web
  mobile:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: subosito/flutter-action@v2
        with: {channel: stable}
      - run: flutter pub get && flutter analyze --no-fatal-infos --no-fatal-warnings
        working-directory: spare_parts_app_new
''')
new_file(".github/dependabot.yml", "version: 2\nupdates:\n" + "".join(
    f"  - package-ecosystem: {e}\n    directory: {d}\n    schedule: {{interval: monthly}}\n"
    for e, d in (("maven", "/backend"), ("npm", "/frontend-web"), ("pub", "/spare_parts_app_new"))))

# ---- 3. Web: recovers by itself and says what is happening ----
API = WEB + "services/api.ts"
sub(API, "api.interceptors.response.use(\n  (response) => response,", '''// Tell the UI when a request is slow, and retry safe reads that failed briefly
let slow = 0;
const notify = () => window.dispatchEvent(new CustomEvent('api-slow', { detail: slow > 0 }));
const done = (config: any) => {
  if (!config?.slowTimer) return;
  clearTimeout(config.slowTimer);
  config.slowTimer = 0;
  if (config.wasSlow) { config.wasSlow = false; slow--; notify(); }
};
api.interceptors.request.use((config: any) => {
  config.slowTimer = window.setTimeout(() => { config.wasSlow = true; slow++; notify(); }, 4000);
  return config;
});
api.interceptors.response.use(
  (response) => { done(response.config); return response; },
  async (error) => {
    const config: any = error.config;
    done(config);
    const temporary = !error.response || [502, 503, 504].includes(error.response.status);
    if (config?.method === 'get' && temporary && error.code !== 'ERR_CANCELED' && (config.retries ?? 0) < 2) {
      config.retries = (config.retries ?? 0) + 1;
      await new Promise(r => setTimeout(r, 2000 * config.retries));
      return api(config);
    }
    return Promise.reject(error);
  }
);

api.interceptors.response.use(
  (response) => response,''')
new_file(WEB + "components/ConnectionBanner.tsx", '''import { useEffect, useState } from 'react';

export default function ConnectionBanner() {
  const [online, setOnline] = useState(navigator.onLine);
  const [slow, setSlow] = useState(false);
  useEffect(() => {
    const net = () => setOnline(navigator.onLine);
    const wait = (e: Event) => setSlow((e as CustomEvent).detail);
    window.addEventListener('online', net);
    window.addEventListener('offline', net);
    window.addEventListener('api-slow', wait);
    return () => {
      window.removeEventListener('online', net);
      window.removeEventListener('offline', net);
      window.removeEventListener('api-slow', wait);
    };
  }, []);
  if (online && !slow) return null;
  return (
    <div role="status" className="fixed top-3 left-1/2 -translate-x-1/2 z-[100] rounded-full bg-slate-900 px-4 py-2 text-sm text-white shadow-lg whitespace-nowrap">
      {online ? 'Server is taking a while. Please wait…' : 'You are offline. Check your internet.'}
    </div>
  );
}
''')
M = WEB + "main.tsx"
sub(M, "import api from './services/api'", "import api from './services/api'\nimport ConnectionBanner from './components/ConnectionBanner'")
sub(M, "              <App />\n", "              <ConnectionBanner />\n              <App />\n")
# After a new deploy, old tabs request files that no longer exist: reload once
sub(WEB + "components/ErrorBoundary.tsx", "console.error('App crashed:', error, info);\n", '''console.error('App crashed:', error, info);
    const staleFile = /dynamically imported module|module script failed/i.test(String(error?.message));
    const last = Number(sessionStorage.getItem('reloadedAt') || 0);
    if (staleFile && Date.now() - last > 60000) {
      sessionStorage.setItem('reloadedAt', String(Date.now()));
      window.location.reload();
    }
''')

# ---- 4. UI comfort ----
css = WEB + "index.css"
if "/* comfort */" not in load(css):
    files[css] += '''
/* comfort */
:focus-visible { outline: 3px solid #2563eb; outline-offset: 2px; }
a { color: #1d4ed8; }
button:not(:disabled) { cursor: pointer; }
button:disabled { cursor: not-allowed; }
@media (max-width: 640px) { input, select, textarea { font-size: 16px !important; } }
@media (prefers-reduced-motion: reduce) { *, *::before, *::after { animation: none !important; transition: none !important; } }
'''
sub("spare_parts_app_new/lib/main.dart", "  runApp(\n", '''  // Plain message instead of a blank or red screen if one widget fails
  ErrorWidget.builder = (_) => const Material(
        child: Center(
          child: Text('This part did not load. Go back and try again.',
              textDirection: TextDirection.ltr, textAlign: TextAlign.center),
        ),
      );

  runApp(
''')

if problems:
    sys.exit("Nothing was changed. These did not match:\n  " + "\n  ".join(problems))
changed = 0
for rel, text in files.items():
    path = ROOT / rel
    data = (text.replace("\n", "\r\n") if crlf.get(rel) else text).encode("utf-8")
    if path.exists():
        if path.read_bytes() == data:
            continue
        bak = ROOT / ".patch_backup_update" / rel
        if not bak.exists():
            bak.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(path, bak)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data)
    changed += 1
    print("patched", rel)
print(f"Done: {changed} file(s) changed.")