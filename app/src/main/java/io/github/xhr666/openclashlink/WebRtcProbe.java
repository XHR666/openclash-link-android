package io.github.xhr666.openclashlink;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Collects public ICE candidates so a browser-style WebRTC leak is visible. */
public final class WebRtcProbe {
    public interface Callback {
        void onResult(List<String> publicIps, String error);
    }

    private WebRtcProbe() {
    }

    public static void run(Activity activity, Callback callback) {
        if (activity == null || activity.isFinishing()) return;
        final Handler main = new Handler(Looper.getMainLooper());
        final List<String> found = Collections.synchronizedList(new ArrayList<>());
        final boolean[] finished = new boolean[1];
        final WebView[] webView = new WebView[1];

        Runnable finish = () -> {
            if (finished[0]) return;
            finished[0] = true;
            try {
                if (webView[0] != null) {
                    ((ViewGroup) webView[0].getParent()).removeView(webView[0]);
                    webView[0].destroy();
                }
            } catch (Exception ignored) {
            }
            callback.onResult(new ArrayList<>(found), null);
        };

        try {
            WebView wv = new WebView(activity);
            webView[0] = wv;
            wv.setVisibility(View.INVISIBLE);
            wv.getSettings().setJavaScriptEnabled(true);
            wv.addJavascriptInterface(new Object() {
                @JavascriptInterface
                public void candidate(String raw) {
                    String ip = extractCandidateIp(raw);
                    if (ip != null && isPublic(ip)) {
                        synchronized (found) {
                            if (!found.contains(ip)) found.add(ip);
                        }
                    }
                }

                @JavascriptInterface
                public void done() {
                    main.post(finish);
                }
            }, "AndroidBridge");
            activity.addContentView(wv, new ViewGroup.LayoutParams(1, 1));
            String html = "<!doctype html><meta charset=utf-8><script>"
                    + "const pc=new RTCPeerConnection({iceServers:[{urls:'stun:stun.l.google.com:19302'}]});"
                    + "pc.onicecandidate=e=>{if(e.candidate)AndroidBridge.candidate(e.candidate.candidate);};"
                    + "pc.onicegatheringstatechange=()=>{if(pc.iceGatheringState==='complete')AndroidBridge.done();};"
                    + "pc.createDataChannel('x');pc.createOffer().then(o=>pc.setLocalDescription(o));"
                    + "setTimeout(()=>AndroidBridge.done(),6000);"
                    + "</script>";
            wv.loadDataWithBaseURL("https://localhost/", html, "text/html", "UTF-8", null);
            main.postDelayed(finish, 7500);
        } catch (Exception e) {
            callback.onResult(new ArrayList<>(), e.getMessage() == null
                    ? "WebRTC 不可用" : e.getMessage());
        }
    }

    private static String extractCandidateIp(String candidate) {
        if (candidate == null) return null;
        String[] p = candidate.split(" ");
        for (int i = 0; i < p.length - 2; i++) {
            if ("typ".equals(p[i])) {
                String type = p[i + 1];
                if (!"srflx".equals(type) && !"relay".equals(type) && !"host".equals(type)) return null;
                return i >= 2 ? p[i - 2] : null;
            }
        }
        return null;
    }

    private static boolean isPublic(String ip) {
        if (ip == null || ip.isEmpty() || ip.endsWith(".local")) return false;
        if (ip.startsWith("10.") || ip.startsWith("127.") || ip.startsWith("169.254.")
                || ip.startsWith("192.168.") || ip.startsWith("fe80:")
                || ip.startsWith("fc") || ip.startsWith("fd")) return false;
        if (ip.startsWith("172.")) {
            try {
                int second = Integer.parseInt(ip.split("\\.")[1]);
                if (second >= 16 && second <= 31) return false;
            } catch (Exception ignored) {
            }
        }
        return ip.contains(".") || ip.contains(":");
    }
}
