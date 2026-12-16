package org.dynmap;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Scanner;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.dynmap.common.DynmapPlayer;

/**
 * Notify-only update check for the jaredlyon/dynmap-updated fork. At startup and every 24 hours it asks
 * api.github.com for the commit behind this platform's release tag (e.g. v3.9-paper-26.4) and compares it
 * with the commit this jar was built from. It never downloads anything. Disable with update-check: false.
 */
final class UpdateChecker {
    private static final String REPO = "jaredlyon/dynmap-updated";
    private final String tag;
    private final String builtSha;
    private final ScheduledExecutorService timer;
    private volatile boolean newer;

    /** Returns null when the build embeds no commit (dev/CI builds) or the MC version is unknown. */
    static UpdateChecker start(String coreVersion, String platform, String mcVersion) {
        int jl = coreVersion.indexOf("-jl.");
        int dash = coreVersion.indexOf('-');
        if (jl < 0 || mcVersion == null) return null;
        String[] mc = mcVersion.split("\\.");
        if (mc.length < 2) return null;
        String plat = "CraftBukkit".equals(platform) ? "paper" : "fabric";
        return new UpdateChecker("v" + coreVersion.substring(0, dash) + "-" + plat + "-" + mc[0] + "." + mc[1], coreVersion.substring(jl + 4));
    }

    private UpdateChecker(String tag, String builtSha) {
        this.tag = tag;
        this.builtSha = builtSha;
        timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "Dynmap update check");
            t.setDaemon(true);
            return t;
        });
        timer.scheduleAtFixedRate(this::check, 0, 24, TimeUnit.HOURS);
    }

    private String url() {
        return "https://github.com/" + REPO + "/releases/tag/" + tag;
    }

    private void check() {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL("https://api.github.com/repos/" + REPO + "/commits/" + tag).openConnection();
            c.setRequestProperty("Accept", "application/vnd.github.sha");
            c.setRequestProperty("User-Agent", "dynmap-updated");
            c.setConnectTimeout(10000);
            c.setReadTimeout(10000);
            if (c.getResponseCode() != 200) {
                Log.verboseinfo("Update check for " + tag + ": HTTP " + c.getResponseCode());
                return;
            }
            String sha;
            try (Scanner s = new Scanner(c.getInputStream(), "UTF-8")) {
                sha = s.hasNext() ? s.next() : "";
            }
            boolean wasNewer = newer;
            newer = sha.length() >= 7 && !sha.startsWith(builtSha);
            if (newer && !wasNewer) {
                Log.info("A newer build of dynmap-updated is available: " + url());
            } else if (!newer) {
                Log.verboseinfo("dynmap-updated build " + builtSha + " is the latest for " + tag);
            }
        } catch (Exception e) {
            Log.verboseinfo("Update check failed: " + e);
        }
    }

    void notifyIfOp(DynmapPlayer p) {
        if (newer && p.isOp()) {
            p.sendMessage("[dynmap] A newer build of dynmap-updated is available: " + url());
        }
    }

    void stop() {
        timer.shutdownNow();
    }
}
