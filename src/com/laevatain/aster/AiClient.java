package com.laevatain.aster;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * AI 碎念的 API 客户端（OpenAI 兼容的 /chat/completions）。
 *
 * <p><b>核心设计：批量预生成 + 本地缓存。</b>
 *
 * <p>一次请求让模型返回 {@link AiConfig#BATCH} 句话存到本地，
 * 展示时直接从缓存取 —— 显示零延迟，API 调用量降到 1/BATCH。
 * 如果每次要说话才发请求，一来要等 1~3 秒（桌宠「卡住才说话」体验很差），
 * 二来请求次数直接等于花钱。
 *
 * <p>缓存用完（或从没生成过）时才在后台补一批。
 */
public final class AiClient {

    private static final String TAG = "AsterAI";
    private static final int TIMEOUT_MS = 25000;

    /** 缓存里的句子。volatile 保证跨线程可见，ArrayList 本身只允许单线程写 */
    private static final List<String> cache = new ArrayList<String>();
    private static volatile boolean fetching = false;

    public interface Callback {
        void onDone(boolean ok, String message);
    }

    private AiClient() { }

    // ------------------------------------------------------------ 缓存

    /** 缓存里还有几句 */
    public static synchronized int cached() { return cache.size(); }

    /**
     * 取一句并从缓存移除。
     *
     * @return 缓存非空时返回一句话，否则返回 null（调用方应改用兜底台词）
     */
    public static synchronized String take() {
        if (cache.isEmpty()) return null;
        return cache.remove(0);
    }

    /** 清空缓存（切换人设 / 关闭功能时调用） */
    public static synchronized void clearCache() { cache.clear(); }

    /** 是否正在请求中（避免并发重复发请求烧钱） */
    public static boolean isFetching() { return fetching; }

    // ------------------------------------------------------------ 补货

    /**
     * 后台补一批到缓存里。
     *
     * <p>已经够用或正在请求时直接返回，不重复发请求。
     *
     * @param characterName 当前角色名（写进 prompt 让语气贴合）
     */
    public static void refillAsync(final Context ctx, final String characterName) {
        if (!AiConfig.isEnabled(ctx) || !AiConfig.isReady(ctx)) return;
        if (fetching) return;
        if (cached() >= AiConfig.BATCH) return;

        fetching = true;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Result r = fetchBatch(ctx, characterName, AiConfig.BATCH);
                    if (r.ok) {
                        synchronized (AiClient.class) {
                            for (String s : r.lines) {
                                if (cache.size() >= AiConfig.BATCH * 2) break;   // 别攒太多
                                cache.add(s);
                            }
                        }
                        LogCat.log(ctx, "AI", "refilled " + r.lines.size() + ", cached=" + cached());
                    } else {
                        LogCat.log(ctx, "AI", "refill failed: " + r.message);
                    }
                } catch (Throwable t) {
                    LogCat.log(ctx, "AI", "refill crashed: " + t);
                } finally {
                    fetching = false;
                }
            }
        }, "aster-ai-refill").start();
    }

    // ------------------------------------------------------------ 请求

    /** 带回调的同步请求（给设置页的「测试连接」用） */
    public static void testAsync(final Context ctx, final Callback cb) {
        new Thread(new Runnable() {
            @Override public void run() {
                Result r = fetchBatch(ctx, null, 1);
                if (cb != null) cb.onDone(r.ok, r.ok ? (r.lines.isEmpty() ? "" : r.lines.get(0)) : r.message);
            }
        }, "aster-ai-test").start();
    }

    private static final class Result {
        final boolean ok;
        final String message;
        final List<String> lines = new ArrayList<String>();
        Result(boolean ok, String message) { this.ok = ok; this.message = message; }
    }

    /**
     * 发一次请求，让模型返回 n 句话。
     *
     * <p>实现上让模型「每行一句」，再按行拆开 —— 比要求 JSON 数组更稳，
     * 因为小模型经常把 JSON 格式写坏。
     */
    private static Result fetchBatch(Context ctx, String characterName, int n) {
        String base = AiConfig.getBaseUrl(ctx);
        String model = AiConfig.getModel(ctx);
        // key 允许为空：本地网关（Ollama / LM Studio）和关闭鉴权的聚合网关不需要
        String key = AiConfig.getApiKey(ctx);
        if (base.length() == 0 || model.length() == 0) {
            return new Result(false, ctx.getString(R.string.ai_err_not_configured));
        }

        String url = AiConfig.chatUrl(base);
        HttpURLConnection conn = null;
        try {
            JSONObject body = new JSONObject();
            body.put("model", model);
            body.put("temperature", 0.9);       // 高一点，让每句都不一样
            /*
             * max_tokens 要给得宽裕。
             *
             * 实测：推理模型（reasoning_content）会把绝大部分预算花在思考上。
             * 6 句话的请求设 400，reasoning 吃掉 378，content 只剩 30 字（3 句），
             * 而且 finish_reason=length 被截断。
             *
             * 所以按「每句 60 字正文 + 每句 300 字思考」估算。
             * 多给不会被计费（模型用多少算多少），给少了会被截断。
             */
            body.put("max_tokens", 60 * n + 300 * n + 100);

            JSONArray messages = new JSONArray();
            messages.put(new JSONObject()
                    .put("role", "system")
                    .put("content", systemPrompt(ctx, characterName, n)));
            messages.put(new JSONObject()
                    .put("role", "user")
                    .put("content", "现在说 " + n + " 句话。"));
            body.put("messages", messages);

            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Accept", "application/json");

            /*
             * 认证头只在有 key 时才发。
             *
             * 不能无脑发 "Bearer "（空值）：Ollama 和部分聚合网关会对空 Bearer
             * 返回 401，等于把「不需要 key」的网关给弄坏了。
             */
            if (key.length() > 0) {
                conn.setRequestProperty("Authorization", "Bearer " + key);
            }

            /*
             * 自定义请求头放在最后设置 —— 这样用户能覆盖上面任何一个默认值
             * （比如有的网关用 X-Api-Key 而不是 Bearer，直接在这里写就能覆盖）。
             */
            int applied = 0;
            for (String[] kv : AiConfig.parseHeaders(AiConfig.getHeaders(ctx))) {
                try {
                    conn.setRequestProperty(kv[0], kv[1]);
                    applied++;
                } catch (Throwable t) {
                    // 非法头名/值会被 HttpURLConnection 抛异常，跳过这一条而不是整个失败
                    LogCat.log(ctx, "AI", "bad header skipped: " + kv[0]);
                }
            }
            if (applied > 0) LogCat.log(ctx, "AI", "applied " + applied + " custom header(s)");

            byte[] payload = body.toString().getBytes("UTF-8");
            conn.setFixedLengthStreamingMode(payload.length);
            OutputStream os = conn.getOutputStream();
            os.write(payload);
            os.close();

            int code = conn.getResponseCode();
            if (code >= 400) {
                String err = readAll(code >= 500 ? conn.getErrorStream() : conn.getInputStream());
                // 错误体可能很长，且可能含 key 回显，只截前 300 字
                if (err != null && err.length() > 300) err = err.substring(0, 300) + "…";
                return new Result(false, "HTTP " + code + " " + (err == null ? "" : err));
            }

            String resp = readAll(conn.getInputStream());
            JSONObject root = new JSONObject(resp);
            JSONArray choices = root.optJSONArray("choices");
            if (choices == null || choices.length() == 0) {
                return new Result(false, ctx.getString(R.string.ai_err_empty_reply));
            }
            JSONObject msg = choices.getJSONObject(0).optJSONObject("message");
            String content = msg == null ? "" : msg.optString("content", "");

            /*
             * 推理模型（DeepSeek-R1 / o1 / 部分 glm）会把正文放在
             * reasoning_content 里，content 可能为空。
             *
             * 实测：max_tokens 不够时 content 直接是空串，正文全在
             * reasoning_content 里。这里做兜底 —— 从 reasoning 里把
             * 最终那几行捞出来（它通常在末尾，且带编号）。
             */
            if (content.trim().length() == 0 && msg != null) {
                String reasoning = msg.optString("reasoning_content", "");
                if (reasoning.trim().length() > 0) {
                    content = salvageFromReasoning(reasoning);
                    LogCat.log(ctx, "AI", "content empty, salvaged "
                            + content.length() + " chars from reasoning_content");
                }
            }

            if (content.trim().length() == 0) {
                String fr = choices.getJSONObject(0).optString("finish_reason", "");
                // 截断时给出更明确的提示，而不是笼统的「没有内容」
                if ("length".equals(fr)) {
                    return new Result(false, ctx.getString(R.string.ai_err_truncated));
                }
                return new Result(false, ctx.getString(R.string.ai_err_empty_reply));
            }

            Result r = new Result(true, "");
            for (String ln : content.split("\\r?\\n")) {
                String s = cleanLine(ln);
                if (s != null) r.lines.add(s);
            }
            if (r.lines.isEmpty()) {
                return new Result(false, ctx.getString(R.string.ai_err_empty_reply));
            }
            return r;
        } catch (Throwable t) {
            return new Result(false, String.valueOf(t.getMessage()));
        } finally {
            if (conn != null) try { conn.disconnect(); } catch (Throwable t) { }
        }
    }

    /**
     * 从 reasoning_content 里捞出最终那几行。
     *
     * <p>推理模型的思考过程通常长这样：
     * <pre>
     *   The user wants me to be a desktop pet...
     *   Let me write 6 lines:
     *   1. 咦，你终于上线啦？
     *   2. 今天也要给我发工资哦！
     *   ...
     *   These fit her character: ...
     * </pre>
     *
     * <p>策略：只保留「带编号的行」，因为那几乎一定是最终答案；
     * 纯散文段落（英文分析、字数核对）一律丢掉。
     * 捞不到就返回空串，让上层按「没有内容」处理 —— 宁可失败，
     * 也不要把模型的思考过程当台词显示出来。
     */
    private static String salvageFromReasoning(String reasoning) {
        StringBuilder sb = new StringBuilder();
        for (String ln : reasoning.split("\\r?\\n")) {
            String t = ln.trim();
            // 必须是 "数字." 或 "数字、" 开头
            if (!t.matches("^\\d+\\s*[.、)）].*")) continue;
            /*
             * 丢掉模型「自检字数」时重复抄的那几行。
             *
             * 实测 reasoning 里会有：
             *   1. 咦，你终于上线啦？
             *   ...
             *   1. 咦，你终于上线啦？ - 9 chars ✓
             *
             * 后者带 " chars"、"字"、"✓" 这类标记，是核对不是答案。
             */
            if (t.matches(".*(\\d+\\s*(chars?|characters?|字|字符)|[✓✔√]).*")) continue;
            String body = cleanLine(t);
            if (body != null) sb.append(body).append('\n');
        }
        return sb.toString().trim();
    }

    /** 去掉编号、引号、空白；过滤掉空行和太长的句子 */
    private static String cleanLine(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.length() == 0) return null;
        // 去掉模型爱加的「1. 」「- 」「• 」前缀
        s = s.replaceFirst("^\\s*(\\d+[.、)）]|[-*•])\\s*", "");
        // 去掉首尾成对的引号
        if (s.length() >= 2) {
            char a = s.charAt(0), b = s.charAt(s.length() - 1);
            if ((a == '"' && b == '"') || (a == '「' && b == '」')
                    || (a == '“' && b == '”') || (a == '\'' && b == '\'')) {
                s = s.substring(1, s.length() - 1).trim();
            }
        }
        if (s.length() == 0) return null;
        // 太长的句子在气泡里放不下
        if (s.length() > 40) s = s.substring(0, 40) + "…";
        return s;
    }

    /** 拼 system prompt：人设 + 输出格式要求 */
    private static String systemPrompt(Context ctx, String characterName, int n) {
        StringBuilder sb = new StringBuilder();
        String persona = AiConfig.getPersona(ctx);
        if (persona != null && persona.trim().length() > 0) {
            sb.append(persona.trim());
        } else {
            // 没导入人设时用通用兜底，保证功能可用
            sb.append(ctx.getString(R.string.ai_default_persona));
        }
        if (characterName != null && characterName.length() > 0) {
            sb.append("\n\n").append(ctx.getString(R.string.ai_prompt_role, characterName));
        }
        sb.append("\n\n").append(ctx.getString(R.string.ai_prompt_format, n));
        return sb.toString();
    }

    // ------------------------------------------------------------ 人设解析

    /**
     * 从人设文件里提取 prompt 文本。
     *
     * <p>支持的格式：md / txt / yml / yaml / json / toml。
     *
     * <p>策略：<b>优先当纯文本</b>（md/txt 最自然，直接整段用）；
     * 如果是结构化格式，尝试提取常见字段名
     * （persona / prompt / system / system_prompt / role / content / description），
     * 提取不到就退回纯文本。
     *
     * <p>为什么不做完整解析：YAML / TOML 各需要一套解析器，
     * 而这里要的只是「一段描述文本」，严格解析的收益远低于成本。
     *
     * @return 提取出的文本；文件为空返回 ""
     */
    public static String parsePersona(String fileName, String content) {
        if (content == null) return "";
        String text = content.trim();
        if (text.length() == 0) return "";

        String lower = fileName == null ? "" : fileName.toLowerCase();
        boolean structured = lower.endsWith(".json") || lower.endsWith(".toml")
                || lower.endsWith(".yml") || lower.endsWith(".yaml");
        if (!structured) return text;

        String[] keys = { "persona", "system_prompt", "systemPrompt", "system",
                "prompt", "role", "description", "content" };

        // JSON：用 org.json 严格解析，取值最准
        if (lower.endsWith(".json")) {
            try {
                JSONObject o = new JSONObject(text);
                for (String k : keys) {
                    String v = o.optString(k, "");
                    if (v.trim().length() > 0) return v.trim();
                }
                // 可能是 { "messages": [ { "role": "system", "content": "..." } ] }
                JSONArray msgs = o.optJSONArray("messages");
                if (msgs != null) {
                    for (int i = 0; i < msgs.length(); i++) {
                        JSONObject m = msgs.optJSONObject(i);
                        if (m == null) continue;
                        if ("system".equals(m.optString("role", ""))) {
                            String v = m.optString("content", "");
                            if (v.trim().length() > 0) return v.trim();
                        }
                    }
                }
            } catch (Throwable t) {
                // 不是合法 JSON，退回纯文本
            }
            return text;
        }

        // YAML / TOML：两者都是「key: value」或「key = value」，用同一套宽松匹配
        for (String k : keys) {
            String v = extractKeyValue(text, k);
            if (v != null && v.length() > 0) return v;
        }
        return text;
    }

    /**
     * 从 YAML/TOML 文本里宽松提取一个键的值。
     *
     * <p>支持三种写法：
     * <pre>
     *   key: 单行值
     *   key = "单行值"
     *   key: |          （YAML 块标量，后面缩进行）
     *     多行内容
     * </pre>
     */
    private static String extractKeyValue(String text, String key) {
        String[] lines = text.split("\\r?\\n");
        for (int i = 0; i < lines.length; i++) {
            String ln = lines[i];
            String trimmed = ln.trim();
            if (trimmed.startsWith("#")) continue;                    // 注释
            int idx = indexOfKey(trimmed, key);
            if (idx < 0) continue;

            String rest = trimmed.substring(idx + key.length()).trim();
            // 跳过分隔符 ':' 或 '='
            if (rest.startsWith(":") || rest.startsWith("=")) {
                rest = rest.substring(1).trim();
            } else {
                continue;                                              // 键名只是前缀，不匹配
            }
            // 去掉行尾注释（YAML 用 #，TOML 用 #）
            int hash = rest.indexOf(" #");
            if (hash > 0) rest = rest.substring(0, hash).trim();

            if (rest.equals("|") || rest.equals(">") || rest.equals("|-")
                    || rest.equals(">-") || rest.equals("|+")) {
                // 块标量：收集后续缩进行
                StringBuilder sb = new StringBuilder();
                for (int j = i + 1; j < lines.length; j++) {
                    String c = lines[j];
                    if (c.trim().length() == 0) { sb.append('\n'); continue; }
                    if (!Character.isWhitespace(c.charAt(0))) break;   // 缩进结束
                    sb.append(c.trim()).append('\n');
                }
                String v = sb.toString().trim();
                if (v.length() > 0) return v;
                continue;
            }

            String v = unquote(rest);
            if (v.length() > 0) return v;
        }
        return null;
    }

    /** 找到「行首（可带 - 前缀）且后面紧跟分隔符」的键位置 */
    private static int indexOfKey(String line, String key) {
        String l = line;
        int off = 0;
        if (l.startsWith("- ")) { off = 2; l = l.substring(2); }
        if (!l.startsWith(key)) return -1;
        int after = key.length();
        if (after >= l.length()) return -1;
        char c = l.charAt(after);
        if (c != ':' && c != '=' && c != ' ') return -1;
        return off;
    }

    private static String unquote(String s) {
        String v = s.trim();
        if (v.length() >= 2) {
            char a = v.charAt(0), b = v.charAt(v.length() - 1);
            if ((a == '"' && b == '"') || (a == '\'' && b == '\'')) {
                v = v.substring(1, v.length() - 1);
            }
        }
        return v.trim();
    }

    private static String readAll(InputStream in) {
        if (in == null) return null;
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            return null;
        }
    }
}
