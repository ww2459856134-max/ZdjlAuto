package com.zdjl.auto.service;

import com.zdjl.auto.util.Prefs;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import android.util.Base64;

/**
 * v2.24.68 百度云 OCR 客户端（通用文字识别·高精度含位置版）。
 *
 * <p>定位：OCR_TEXT 的可选云端引擎——识别质量最高，但需联网、有延迟、
 * 免费额度有限（个人约 500~1000 次/月），适合低频高精度场景，
 * 不适合找字点击的 300ms 轮询。API Key/SecretKey 存全局设置。
 */
public final class BaiduOcrClient {

    /** 云端识别失败（配置缺失/网络/接口错误），消息可直接展示给用户。 */
    public static final class OcrException extends RuntimeException {
        public OcrException(String msg) {
            super(msg);
        }
    }

    private static final String TOKEN_URL =
            "https://aip.baidubce.com/oauth/2.0/token";
    private static final String OCR_URL =
            "https://aip.baidubce.com/rest/2.0/ocr/v1/accurate";

    private BaiduOcrClient() {
    }

    // ------------------------------------------------------ 密钥管理

    private static android.content.SharedPreferences prefs(Context ctx) {
        return Prefs.of(ctx, Prefs.BAIDU_OCR);
    }

    /** 密钥是否已配置。 */
    public static boolean isConfigured(Context ctx) {
        return !prefs(ctx).getString("ak", "").trim().isEmpty()
                && !prefs(ctx).getString("sk", "").trim().isEmpty();
    }

    public static void saveKeys(Context ctx, String ak, String sk) {
        prefs(ctx).edit()
                .putString("ak", ak == null ? "" : ak.trim())
                .putString("sk", sk == null ? "" : sk.trim())
                // 换密钥后旧 token 作废
                .remove("token").putLong("tokenExp", 0)
                .apply();
    }

    public static String getAk(Context ctx) {
        return prefs(ctx).getString("ak", "");
    }

    public static String getSk(Context ctx) {
        return prefs(ctx).getString("sk", "");
    }

    // ------------------------------------------------------ access_token

    /** 取有效 token（缓存 29 天，百度 token 有效期 30 天）。 */
    private static synchronized String accessToken(Context ctx)
            throws Exception {
        android.content.SharedPreferences p = prefs(ctx);
        String token = p.getString("token", "");
        long exp = p.getLong("tokenExp", 0);
        if (!token.isEmpty() && System.currentTimeMillis() < exp) {
            return token;
        }
        String ak = p.getString("ak", "").trim();
        String sk = p.getString("sk", "").trim();
        if (ak.isEmpty() || sk.isEmpty()) {
            throw new OcrException("未配置百度云密钥（设置 → 百度云 OCR）");
        }
        String url = TOKEN_URL + "?grant_type=client_credentials"
                + "&client_id=" + URLEncoder.encode(ak, "UTF-8")
                + "&client_secret=" + URLEncoder.encode(sk, "UTF-8");
        String body = httpPost(url, "", null);
        JSONObject jo = new JSONObject(body);
        if (jo.has("error")) {
            throw new OcrException("获取 token 失败："
                    + jo.optString("error_description", "密钥无效"));
        }
        String tk = jo.optString("access_token", "");
        if (tk.isEmpty()) {
            throw new OcrException("获取 token 失败：响应无 access_token");
        }
        // 提前 1 天过期，防边界
        p.edit().putString("token", tk)
                .putLong("tokenExp",
                        System.currentTimeMillis() + 29L * 24 * 3600 * 1000)
                .apply();
        return tk;
    }

    // ------------------------------------------------------ 识别

    /**
     * 高精度含位置版：返回行列表（words + 框）。百度不返回逐行置信度，
     * Line.conf 恒为 1（视作通过置信度过滤）。
     */
    public static List<OcrCore.Line> recognize(Context ctx, Bitmap bmp)
            throws Exception {
        if (bmp == null) {
            throw new OcrException("截图为空");
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.JPEG, 92, bos);
        String b64 = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
        String url = OCR_URL + "?access_token="
                + URLEncoder.encode(accessToken(ctx), "UTF-8");
        String body = "image="
                + URLEncoder.encode(b64, "UTF-8")
                + "&recognize_granularity=big";
        String resp = httpPost(url, body,
                "application/x-www-form-urlencoded");
        JSONObject jo = new JSONObject(resp);
        int code = jo.optInt("error_code", 0);
        if (code != 0) {
            throw new OcrException("百度云识别失败(" + code + ")："
                    + jo.optString("error_msg", "未知错误"));
        }
        List<OcrCore.Line> out = new ArrayList<>();
        JSONArray arr = jo.optJSONArray("words_result");
        if (arr == null) {
            return out; // 无文字
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject w = arr.getJSONObject(i);
            String text = w.optString("words", "").trim();
            if (text.isEmpty()) {
                continue;
            }
            JSONObject loc = w.optJSONObject("location");
            Rect box = new Rect(0, 0, 1, 1);
            if (loc != null) {
                box = new Rect(loc.optInt("left", 0),
                        loc.optInt("top", 0),
                        loc.optInt("left", 0) + loc.optInt("width", 1),
                        loc.optInt("top", 0) + loc.optInt("height", 1));
            }
            out.add(new OcrCore.Line(text, 1f, box));
        }
        return out;
    }

    // ------------------------------------------------------ HTTP

    private static String httpPost(String url, String body,
            String contentType) throws Exception {
        HttpURLConnection conn =
                (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            if (contentType != null) {
                conn.setRequestProperty("Content-Type", contentType);
            }
            conn.setDoOutput(true);
            if (body != null && !body.isEmpty()) {
                conn.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
            }
            int code = conn.getResponseCode();
            InputStream is = code >= 400
                    ? conn.getErrorStream() : conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while (is != null && (n = is.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            String resp = new String(bos.toByteArray(),
                    StandardCharsets.UTF_8);
            if (code >= 400) {
                throw new OcrException("HTTP " + code + "：" + resp);
            }
            return resp;
        } finally {
            conn.disconnect();
        }
    }
}
