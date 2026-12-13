# Known issues

Problems found in Komikku's code that are known but not fixed yet, usually because they are rare, minor or need a bigger change than the work that found them. Each entry says where the problem is, how to hit it, what a fix looks like, and whether upstream (mihon / TachiyomiSY) has fixed it.

When you fix an entry, delete it in the same commit. When you find a problem you won't fix now, add it here instead of leaving it in a review or a commit message. Keep each entry self-contained: name files and functions rather than line numbers, which go stale. Entries are grouped by area (downloads, WebView, Cloudflare): add a new one next to the entries it relates to, the same file or class first, and only at the end when it relates to none.

Severity: **race** = only under a thread-timing window, **minor** = small user impact, **leak** = resources kept longer than needed, **performance** = slow or unresponsive under load, **convention** = breaks a rule in `AGENTS.md` without a user-visible bug.

---

## A request that waits on another thread's request to the same host can deadlock on a Cloudflare challenge

- **Severity:** race (needs an extension that makes a request from inside another and waits for it on a different thread)
- **Where:** `intercept` in `core/common/src/main/kotlin/eu/kanade/tachiyomi/network/interceptor/CloudflareInterceptor.kt`.
- **What happens:** a request to a host that has returned a challenge holds the host's read lock while it is sent. A request made from inside it, such as an extension refreshing a token, only avoids waiting on itself when it runs on the same thread: Kotlin's `write` releases that thread's read holds. If the outer request instead waits for a request made on another thread (an interceptor that runs a second call and blocks on it) and that request gets a challenge, it waits for the write lock, which waits for the outer request's read hold, which waits for it.
- **How to hit it:** an extension whose interceptor runs a blocking call to the same host on another thread, while the host returns a Cloudflare challenge.
- **Fix:** don't hold the read lock across `chain.proceed`: wait for a solve in progress (for example a per-host latch) before sending, instead of holding a lock while sending.
- **Upstream:** not fixed; mihon/main holds the read lock across `chain.proceed` the same way.
