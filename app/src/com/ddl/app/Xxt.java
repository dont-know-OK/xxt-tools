package com.ddl.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLDecoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 学习通只读抓取。选择器全部对照现成开源实现（xuexitong-cli, MIT）移植，
 * 那些正则是对真实账号跑通过的；改这里请连带改 README 的「接口备忘」。
 */
final class Xxt {

    static final String URL_BASE = "https://i.chaoxing.com/base";
    static final String URL_COURSELIST =
            "https://mooc2-ans.chaoxing.com/mooc2-ans/visit/courselistdata";
    static final String URL_STUMIDDLE = "https://mooc1.chaoxing.com/visit/stucoursemiddle";
    static final String URL_WORKLIST = "https://mooc1.chaoxing.com/mooc2/work/list";
    static final String URL_EXAMLIST =
            "https://mooc1-api.chaoxing.com/exam-ans/exam/test/examcode/examlist";
    static final String URL_CHAPTER =
            "https://mooc2-ans.chaoxing.com/mooc2-ans/mycourse/studentcourse";
    static final String URL_SCHEDULE = "https://kb.chaoxing.com/pc/curriculum/getMyLessons";
    static final String URL_LOGIN_MARK = "passport2.chaoxing.com/login";

    // ---------------------------------------------------------------- 数据

    interface Progress {
        void onCourse(int done, int total, String name);
    }

    static final class Course {
        String name = "";
        String teacher = "";
        String courseid = "";
        String clazzid = "";
        String cpi = "";
    }

    static final class Item {
        String course = "";
        String title = "";
        String kind = "hw";      // hw | exam | quiz
        String status = "";
        String url = "";
        long deadlineMs = -1L;
        String deadlineRaw = "";
    }

    static final class Result {
        final List<Item> items = new ArrayList<>();
        final List<Course> courses = new ArrayList<>();
        final JSONObject diag = new JSONObject();
        final JSONObject raw = new JSONObject();      // 解析失败时的原始片段，用来对症改选择器
        final JSONArray courseLog = new JSONArray();  // 每门课抓到几条
        JSONArray allCourses = new JSONArray();       // 账号里全部课程名（给勾选用）
        JSONArray allCoursesFull = new JSONArray();   // 带 courseid/clazzid/cpi，抓文档用
        boolean needPick = false;                     // 本次只列课程，等用户勾选
        int hw = 0, exam = 0, quiz = 0, skipped = 0;
        String error = "";
        long costMs = 0;

        void note(String k, String v) {
            try {
                diag.put(k, v);
            } catch (Exception ignored) {
            }
        }

        JSONArray itemsJson() {
            JSONArray a = new JSONArray();
            for (Item it : items) {
                JSONObject o = new JSONObject();
                try {
                    o.put("course", it.course);
                    o.put("title", it.title);
                    o.put("kind", it.kind);
                    o.put("status", it.status);
                    o.put("url", it.url);
                    o.put("deadlineMs", it.deadlineMs);
                    o.put("deadlineRaw", it.deadlineRaw);
                } catch (Exception ignored) {
                }
                a.put(o);
            }
            return a;
        }

        JSONObject summaryJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("hw", hw);
                o.put("exam", exam);
                o.put("quiz", quiz);
                o.put("courses", courses.size());
                o.put("skipped", skipped);
                o.put("total", items.size());
                o.put("costMs", costMs);
            } catch (Exception ignored) {
            }
            return o;
        }
    }

    // ---------------------------------------------------------------- 正则

    static final Pattern P_FID_JSON = Pattern.compile("\"fid\"\\s*:\\s*\"?(\\d+)\"?");
    static final Pattern P_FID_VAR = Pattern.compile("var fid = '(\\d+)'");
    static final Pattern P_FID_ANY = Pattern.compile("fid[\"']?\\s*[:=]\\s*[\"']?(\\d{3,})");
    static final Pattern P_COURSE_LINK = Pattern.compile(
            "stucoursemiddle\\?courseid=(\\d+)(?:&amp;|&)clazzid=(\\d+)(?:&amp;|&)cpi=(\\d+)");
    static final Pattern P_COURSE_NAME =
            Pattern.compile("course-name[^>]*title=\"([^\"]+)\"");
    static final Pattern P_TEACHER =
            Pattern.compile("class=\"line2 color3\"[^>]*title=\"([^\"]+)\"");
    static final Pattern P_WORK_ITEM = Pattern.compile(
            "<li onclick=\"goTask\\(this\\);\" data=\"([^\"]+)\"[\\s\\S]*?"
                    + "<p class=\"overHidden2 fl\">([^<]+)</p>[\\s\\S]*?"
                    + "<p class=\"status fl\">([^<]*)</p>");
    static final Pattern P_AUTH_TIME = Pattern.compile(
            "作答时间[:：]\\s*(\\d{1,2}-\\d{1,2}\\s+\\d{1,2}:\\d{2})\\s*至\\s*"
                    + "(\\d{1,2}-\\d{1,2}\\s+\\d{1,2}:\\d{2})");
    static final Pattern P_EXAM_ROW =
            Pattern.compile("<tr[^>]*class=\"dataTr\"[^>]*>([\\s\\S]*?)</tr>");
    static final Pattern P_TD = Pattern.compile("<td[^>]*>([\\s\\S]*?)</td>");
    static final Pattern P_SECTION =
            Pattern.compile("<div class=\"chapter_item\"[^>]*title=\"([^\"]*)\"");
    static final Pattern P_SBAR =
            Pattern.compile("class=\"catalog_sbar\"[^>]*>\\s*([\\d.]+)\\s*<");
    static final Pattern P_PENDING =
            Pattern.compile("class=\"catalog_points_yi\"[^>]*>\\s*(\\d+)\\s*<");
    static final Pattern P_PROGRESS =
            Pattern.compile("已完成任务点:\\s*<span[^>]*>(\\d+)</span>/(\\d+)");
    static final Pattern P_MONTH_DAY =
            Pattern.compile("(\\d{1,2})-(\\d{1,2})\\s+(\\d{1,2}):(\\d{2})");

    static final Pattern P_QUIZ_WORD = Pattern.compile(
            "测验|测试|单元测|小测|自测|quiz", Pattern.CASE_INSENSITIVE);

    /** 作业列表结构变体兜底：不要求固定的 class，只认 li + goTask + data。 */
    static final Pattern P_WORK_ITEM_LOOSE = Pattern.compile(
            "<li[^>]*onclick=\"[^\"]*goTask[^\"]*\"[^>]*data=\"([^\"]+)\"[^>]*>([\\s\\S]{0,1500}?)</li>");

    private static final String[] DONE_MARKS =
            {"已完成", "已提交", "待批阅", "已批阅", "已批改"};

    // ---------------------------------------------------------------- 主流程

    static Result scan(java.util.Set<String> only, boolean listOnly, Progress p) {
        long t0 = System.currentTimeMillis();
        Result r = new Result();
        try {
            String base = Http.get(URL_BASE);
            r.note("1.base", "len=" + base.length() + " cookie=" + Http.lastCookieLen
                    + " title=" + titleOf(base));
            // 没 cookie 或拿回来的是登录页 —— 这时候必须喊「没登录」，
            // 绝不能让后面的空列表冒充「都交完了」
            if (Http.lastCookieLen < 20 || isLoginPage(base) || loginRedirect()) {
                r.error = "NOT_LOGGED_IN";
                r.note("1.login", "cookie " + Http.lastCookieLen + " 字符，判定未登录");
                return r;
            }

            String fid = pick(base, P_FID_JSON, P_FID_VAR, P_FID_ANY);
            String fidFrom = "页面";
            if (fid == null) {
                fid = fidFromCookie(Http.lastCookie);
                fidFrom = "cookie";
            }
            r.note("1.5.fid", fid == null ? "没取到（改为不带 fid 查）" : fid + " ←" + fidFrom);

            String listUrl = fid == null
                    ? URL_COURSELIST + "?courseType=1"
                    : URL_COURSELIST + "?courseType=1&courseFid=" + fid
                      + "&courseTeacherid=0&courseOrderBy=0";
            String cl = Http.get(listUrl);
            guard(cl);
            r.courses.addAll(parseCourses(cl));
            int links = countOf(cl, "stucoursemiddle");
            r.note("2.courses", "len=" + cl.length() + " 链接 " + links + " 次，解析出 "
                    + r.courses.size() + " 门");
            if (r.courses.isEmpty()) {
                if (isLoginPage(cl)) {
                    r.error = "NOT_LOGGED_IN";
                    r.note("2.login", "课程列表回的是登录页");
                    return r;
                }
                r.raw.put("courselist",
                        links > 0 ? snip(cl, "stucoursemiddle", 900) : head(cl, 900));
            }

            // 全部课程先存下来（名字给勾选用，id 给抓文档用）
            JSONArray names = new JSONArray();
            JSONArray full = new JSONArray();
            for (Course c : r.courses) {
                names.put(c.name);
                JSONObject co = new JSONObject();
                try {
                    co.put("name", c.name);
                    co.put("courseid", c.courseid);
                    co.put("clazzid", c.clazzid);
                    co.put("cpi", c.cpi);
                    full.put(co);
                } catch (Exception ignored) {
                }
            }
            r.allCourses = names;
            r.allCoursesFull = full;

            // 只扫用户勾过的课；一门都没勾 = 还没选过，先引导去勾。
            // 不再有"没勾就扫全部"这种默认 —— 那会把几十门课一口气撞一遍。
            if (only == null || only.isEmpty()) {
                r.needPick = true;
                r.note("2.5.pick", "还没勾选，列出 " + r.courses.size() + " 门供选择");
                return r;
            }
            List<Course> kept = new ArrayList<>();
            for (Course c : r.courses) {
                if (only.contains(c.name)) kept.add(c);
            }
            if (kept.isEmpty()) {
                r.needPick = true;
                r.note("2.5.scope", "勾的课一门也没匹配上（课程可能改名了），重新勾选");
                return r;
            }
            r.note("2.5.scope", "勾选 " + only.size() + " 门，命中 " + kept.size()
                    + " 门（账号共 " + r.courses.size() + " 门）");
            r.courses.clear();
            r.courses.addAll(kept);

            // 考试表是全校一张表，只拉一次
            try {
                fetchExams(r);
            } catch (NotLoggedIn nl) {
                throw nl;
            } catch (Blocked b) {
                throw b;
            } catch (Exception e) {
                r.note("5.exams", "失败: " + msg(e));
            }

            int total = r.courses.size();
            for (int i = 0; i < total; i++) {
                Course c = r.courses.get(i);
                if (p != null) p.onCourse(i, total, c.name);
                try {
                    fetchCourse(c, r);
                } catch (NotLoggedIn nl) {
                    throw nl;
                } catch (Blocked b) {
                    throw b;      // 已经被拦了，别再拿后面的课去撞墙
                } catch (Exception e) {
                    r.skipped++;
                    r.note("3.course[" + c.name + "]", "失败: " + msg(e));
                }
                sleep(900);
            }
            if (p != null) p.onCourse(total, total, "");
        } catch (NotLoggedIn nl) {
            r.error = "NOT_LOGGED_IN";
        } catch (Blocked b) {
            r.error = "RATE_LIMITED";
            r.note("x.blocked", "被 9010 拦下，扫描中止");
        } catch (Exception e) {
            r.error = msg(e);
        }
        r.costMs = System.currentTimeMillis() - t0;
        Collections.sort(r.items, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                long now = System.currentTimeMillis();
                boolean ae = a.deadlineMs > 0 && a.deadlineMs < now;
                boolean be = b.deadlineMs > 0 && b.deadlineMs < now;
                if (ae != be) return ae ? 1 : -1;
                boolean an = a.deadlineMs <= 0, bn = b.deadlineMs <= 0;
                if (an && bn) return 0;
                if (an) return 1;
                if (bn) return -1;
                return ae ? Long.compare(b.deadlineMs, a.deadlineMs)
                        : Long.compare(a.deadlineMs, b.deadlineMs);
            }
        });
        return r;
    }

    // ---------------------------------------------------------------- 单课

    private static void fetchCourse(Course c, Result r) throws Exception {
        JSONObject log = new JSONObject();
        try {
            log.put("course", c.name);
            String mid = Http.get(URL_STUMIDDLE + "?courseid=" + c.courseid
                    + "&clazzid=" + c.clazzid + "&cpi=" + c.cpi + "&ismooc2=1&v=2");
            // 先记长度和标题再校验：万一被判成反爬，也能知道那一页到底是什么
            log.put("midLen", mid.length());
            log.put("midTitle", titleOf(mid));
            guard(mid);
            String enc = hidden(mid, "enc");
            String openc = hidden(mid, "openc");
            String workEnc = hidden(mid, "workEnc");
            if (workEnc.isEmpty()) workEnc = hiddenCI(mid, "workenc");
            if (workEnc.isEmpty()) workEnc = anyHidden(mid, "work");
            log.put("hasEnc", !enc.isEmpty());
            log.put("hasWorkEnc", !workEnc.isEmpty());

            if (!workEnc.isEmpty() && !enc.isEmpty()) {
                fetchHomework(c, r, enc, openc, workEnc, log);
            } else {
                r.note("hw[" + c.name + "]", "课程页拿不到 enc/workEnc");
                if (r.raw.length() < 8) {
                    r.raw.put("mid." + c.name, snip(mid, "workEnc", 900));
                }
            }

            try {
                fetchChapters(c, r, enc, openc, log);
            } catch (NotLoggedIn nl) {
                throw nl;
            } catch (Exception e) {
                log.put("chError", msg(e));
                r.note("ch[" + c.name + "]", "失败: " + msg(e));
            }
        } finally {
            r.courseLog.put(log);
        }
    }

    private static void fetchHomework(Course c, Result r, String enc, String openc,
                                      String workEnc, JSONObject log) throws Exception {
        String url = URL_WORKLIST + "?courseId=" + c.courseid + "&classId=" + c.clazzid
                + "&cpi=" + c.cpi + "&ut=s&openc=" + enc(openc) + "&enc=" + enc(workEnc)
                + "&t=" + System.currentTimeMillis() + "&stuenc=" + enc(enc)
                + "&isdisplaytable=2";
        String html = Http.get(url);
        guard(html);
        if (html.contains("没有此页面访问权限")) {
            throw new Exception("作业页签名校验失败（enc 不对）");
        }

        List<String[]> rows = new ArrayList<>();
        Matcher m = P_WORK_ITEM.matcher(html);
        while (m.find()) rows.add(new String[]{m.group(1), m.group(2), m.group(3)});
        String how = "标准";
        if (rows.isEmpty()) {
            // 页面结构变体：不认 class，只认 li 上的 goTask + data，标题状态再宽松取
            Matcher f = P_WORK_ITEM_LOOSE.matcher(html);
            while (f.find()) {
                String seg = f.group(2);
                String title = attr(seg, "title=\"([^\"]+)\"");
                if (title == null || title.trim().isEmpty()) title = stripTags(seg);
                rows.add(new String[]{f.group(1), title, guessStatus(seg)});
            }
            how = "兜底";
        }
        log.put("hwHow", how);
        log.put("hwRows", rows.size());
        if (rows.isEmpty()) {
            log.put("hasGoTask", html.contains("goTask"));
            if (r.raw.length() < 8) {
                r.raw.put("work." + c.name,
                        html.contains("goTask") ? snip(html, "goTask", 1000) : head(html, 1000));
            }
        }

        int kept = 0;
        for (String[] row : rows) {
            String rawUrl = decodeUrl(unescape(row[0]));
            String title = unescape(row[1]).trim();
            String status = unescape(row[2]).trim();
            if (isDone(status)) continue;
            kept++;

            Item it = new Item();
            it.course = c.name;
            it.title = title;
            it.kind = "hw";
            it.status = status.isEmpty() ? "未交" : status;
            it.url = rawUrl;
            // 截止时间只存在于详情页
            if (rawUrl.startsWith("http")) {
                try {
                    Dl dl = readDeadline(Http.get(rawUrl));
                    it.deadlineMs = dl.ms;
                    it.deadlineRaw = dl.raw;
                } catch (Exception e) {
                    r.note("hw.detail[" + title + "]", "失败: " + msg(e));
                }
                sleep(140);
            }
            r.items.add(it);
            r.hw++;
        }
        log.put("hwKept", kept);
        // 状态分布：出现「解析到 N 条、未交 0 条」时，看这里就知道全被判成了什么
        java.util.TreeMap<String, Integer> dist = new java.util.TreeMap<>();
        for (String[] row : rows) {
            String st = unescape(row[2]).trim();
            Integer n = dist.get(st);
            dist.put(st, n == null ? 1 : n + 1);
        }
        log.put("statuses", dist.toString());
        if (kept == 0 && !rows.isEmpty() && r.raw.length() < 8) {
            r.raw.put("work." + c.name, snip(html, "status fl", 1400));
        }
        r.note("hw[" + c.name + "]", how + "解析 " + rows.size() + " 条，未交 " + kept
                + "，状态 " + dist);
    }

    private static void fetchChapters(Course c, Result r, String enc, String openc,
                                      JSONObject log) throws Exception {
        String pageUrl = URL_CHAPTER + "?courseid=" + c.courseid + "&clazzid=" + c.clazzid
                + "&cpi=" + c.cpi + "&enc=" + enc(enc) + "&openc=" + enc(openc)
                + "&fromMiddle=1&ut=s&t=" + System.currentTimeMillis();
        String html = Http.get(pageUrl);
        guard(html);
        if (html.contains("没有此页面访问权限")) {
            throw new Exception("章节页签名校验失败");
        }
        Matcher m = P_SECTION.matcher(html);
        int sections = 0, hits = 0;
        while (m.find()) {
            String name = unescape(m.group(1));
            int end = html.indexOf("</li>", m.start());
            String seg = html.substring(m.start(),
                    end > 0 ? Math.min(end, m.start() + 2600) : Math.min(html.length(), m.start() + 2600));
            Matcher sb = P_SBAR.matcher(seg);
            if (!sb.find()) continue;      // 一级章的外壳，不是小节
            sections++;
            if (seg.contains("icon_yiwanc")) continue;   // 已完成的整节
            Matcher pd = P_PENDING.matcher(seg);
            String state = pd.find() ? pd.group(1) + " 个待完成"
                    : (seg.contains("暂未开放") ? "未开放" : "");
            if (state.isEmpty()) continue;
            // 只挑「名字像测验」的未完成小节，避免把视频任务点也刷进便签
            if (!P_QUIZ_WORD.matcher(name).find()) continue;
            hits++;
            Item it = new Item();
            it.course = c.name;
            it.title = name;
            it.kind = "quiz";
            it.status = state;
            it.url = pageUrl;
            it.deadlineMs = -1L;
            r.items.add(it);
            r.quiz++;
        }
        log.put("sections", sections);
        log.put("quizHits", hits);
        if (sections == 0 && r.raw.length() < 8) {
            r.raw.put("ch." + c.name,
                    html.contains("catalog_sbar") ? snip(html, "catalog_sbar", 1000)
                            : head(html, 1000));
        }
        r.note("ch[" + c.name + "]", "小节 " + sections + " 个，测验命中 " + hits);
    }

    private static void fetchExams(Result r) throws Exception {
        String html = Http.get(URL_EXAMLIST);
        r.note("5.examPage", "len=" + html.length() + " 标题=" + titleOf(html)
                + " dataTr=" + countOf(html, "dataTr"));
        guard(html);
        Matcher m = P_EXAM_ROW.matcher(html);
        int rows = 0;
        long now = System.currentTimeMillis();
        while (m.find()) {
            List<String> tds = new ArrayList<>();
            Matcher t = P_TD.matcher(m.group(1));
            while (t.find()) tds.add(unescape(stripTags(t.group(1))).trim());
            if (tds.size() < 9) continue;
            rows++;
            String name = tds.get(1);
            String timeS = tds.get(2);
            String state = tds.get(4);
            String answer = tds.get(5);
            long start = parseFullTime(timeS);
            long end = parseFullTimeEnd(timeS);
            if (name.isEmpty() || start <= 0) continue;
            if (end > 0 && end < now) continue;          // 已经结束的考试不提醒
            if (isDone(answer) || "已结束".equals(state)) continue;
            Item it = new Item();
            it.course = "考试安排";
            it.title = name;
            it.kind = "exam";
            it.status = state.isEmpty() ? "待考" : state;
            it.url = URL_EXAMLIST;
            it.deadlineMs = end > 0 ? end : start;
            it.deadlineRaw = timeS;
            r.items.add(it);
            r.exam++;
        }
        r.note("5.exams", "行 " + rows + "，未结束 " + r.exam);
    }

    // ---------------------------------------------------------------- 解析辅助

    static List<Course> parseCourses(String html) {
        List<Course> out = new ArrayList<>();
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        Matcher m = P_COURSE_LINK.matcher(html);
        while (m.find()) {
            String key = m.group(1) + "/" + m.group(2) + "/" + m.group(3);
            if (!seen.add(key)) continue;
            Course c = new Course();
            c.courseid = m.group(1);
            c.clazzid = m.group(2);
            c.cpi = m.group(3);
            int from = m.end();
            int to = Math.min(html.length(), from + 2600);
            String seg = html.substring(from, to);
            Matcher nm = P_COURSE_NAME.matcher(seg);
            c.name = nm.find() ? unescape(nm.group(1)) : "?";
            Matcher tm = P_TEACHER.matcher(seg);
            c.teacher = tm.find() ? unescape(tm.group(1)) : "";
            out.add(c);
        }
        return out;
    }

    static final class Dl {
        long ms = -1L;
        String raw = "";
    }

    private static Dl readDeadline(String html) {
        Dl out = new Dl();
        String text = stripTags(html);
        Matcher m = P_AUTH_TIME.matcher(text);
        if (!m.find()) return out;
        out.raw = m.group(2).trim();
        out.ms = parseMonthDay(out.raw);
        return out;
    }

    /** "MM-DD HH:MM" 没有年份：取与今天最接近的那一年（跨年作业才排得对）。 */
    static long parseMonthDay(String s) {
        Matcher m = P_MONTH_DAY.matcher(s);
        if (!m.find()) return -1L;
        int mo = Integer.parseInt(m.group(1));
        int d = Integer.parseInt(m.group(2));
        int hh = Integer.parseInt(m.group(3));
        int mm = Integer.parseInt(m.group(4));
        Calendar now = Calendar.getInstance();
        long best = -1L, bestDiff = Long.MAX_VALUE;
        for (int dy = -1; dy <= 1; dy++) {
            Calendar c = Calendar.getInstance();
            c.clear();
            c.set(now.get(Calendar.YEAR) + dy, mo - 1, d, hh, mm, 0);
            long t = c.getTimeInMillis();
            long diff = Math.abs(t - now.getTimeInMillis());
            if (diff < bestDiff) {
                bestDiff = diff;
                best = t;
            }
        }
        return best;
    }

    private static long parseFullTime(String s) {
        return parseFull(s, false);
    }

    private static long parseFullTimeEnd(String s) {
        return parseFull(s, true);
    }

    private static long parseFull(String s, boolean end) {
        try {
            String t = s == null ? "" : s.replace('\u00a0', ' ');
            if (end) {
                int i = t.indexOf("至");
                if (i >= 0) t = t.substring(i + 1);
            }
            Matcher m = Pattern.compile("(\\d{4})-(\\d{1,2})-(\\d{1,2})\\s+(\\d{1,2}):(\\d{2})")
                    .matcher(t);
            if (!m.find()) return -1L;
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA);
            String norm = String.format(Locale.US, "%s-%s-%s %s:%s", m.group(1),
                    pad(m.group(2)), pad(m.group(3)), pad(m.group(4)), m.group(5));
            Date d = f.parse(norm);
            return d == null ? -1L : d.getTime();
        } catch (Exception e) {
            return -1L;
        }
    }

    private static String pad(String s) {
        return s.length() == 1 ? "0" + s : s;
    }

    static boolean isDone(String status) {
        if (status == null) return false;
        for (String k : DONE_MARKS) {
            if (status.contains(k)) return true;
        }
        return false;
    }

    static String hidden(String page, String id) {
        Matcher a = Pattern.compile("id=\"" + id + "\"[^>]*value=\"([^\"]*)\"").matcher(page);
        if (a.find()) return a.group(1);
        Matcher b = Pattern.compile("value=\"([^\"]*)\"[^>]*id=\"" + id + "\"").matcher(page);
        return b.find() ? b.group(1) : "";
    }

    private static String pick(String s, Pattern... ps) {
        for (Pattern p : ps) {
            Matcher m = p.matcher(s);
            if (m.find()) return m.group(1);
        }
        return null;
    }

    static String stripTags(String html) {
        String s = html.replaceAll("(?is)<script.*?</script>", " ");
        s = s.replaceAll("(?is)<style.*?</style>", " ");
        s = s.replaceAll("<[^>]+>", " ");
        s = unescape(s);
        return s.replaceAll("\\s+", " ").trim();
    }

    static String unescape(String s) {
        if (s == null) return "";
        String t = s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
                .replace("&nbsp;", " ");
        Matcher m = Pattern.compile("&#(x?[0-9a-fA-F]+);").matcher(t);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String g = m.group(1);
            try {
                int cp = g.charAt(0) == 'x' || g.charAt(0) == 'X'
                        ? Integer.parseInt(g.substring(1), 16) : Integer.parseInt(g);
                m.appendReplacement(sb, Matcher.quoteReplacement(new String(Character.toChars(cp))));
            } catch (Exception e) {
                m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
            }
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String decodeUrl(String u) {
        if (u == null || u.indexOf('%') < 0) return u == null ? "" : u;
        try {
            return URLDecoder.decode(u, "UTF-8");
        } catch (Exception e) {
            return u;
        }
    }

    /** 只做 URL 编码必要的最小处理，参数值基本都是字母数字。 */
    private static String enc(String v) {
        return v == null ? "" : v;
    }

    private static String msg(Throwable e) {
        String m = e.getMessage();
        return m == null || m.isEmpty() ? e.getClass().getSimpleName() : m;
    }

    // ---------------------------------------------------------------- 诊断辅助

    /**
     * 本学期课表里的课名。
     * 学习通的课程列表是「所有学期」的，34 门里一半是往年课；全扫等于自己撞风控。
     * 不带 week 参数拿到的是当前周，够用来做名字匹配。
     */
    static java.util.Set<String> currentCourses() throws Exception {
        java.util.Set<String> out = new java.util.HashSet<>();
        String json = Http.post(URL_SCHEDULE, "");
        JSONObject o = new JSONObject(json);
        // result 可能是 1、true 或 "1"，别写死
        Object res = o.opt("result");
        boolean okRes = (res instanceof Number && ((Number) res).intValue() == 1)
                || (res instanceof Boolean && ((Boolean) res).booleanValue())
                || (res != null && "1".equals(String.valueOf(res)));
        if (!okRes) {
            throw new Exception("课表接口 result=" + res);
        }
        JSONObject data = o.optJSONObject("data");
        JSONArray arr = data == null ? null : data.optJSONArray("lessonArray");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject l = arr.optJSONObject(i);
                if (l == null) continue;
                String n = l.optString("name", "");
                if (!n.isEmpty()) out.add(n);
            }
        }
        return out;
    }

    /** 课名双向包含匹配（课表里可能带班级/教师后缀）。 */
    static boolean inTerm(String course, java.util.Set<String> term) {
        if (course == null || course.isEmpty()) return false;
        for (String k : term) {
            if (k == null || k.isEmpty()) continue;
            if (course.contains(k) || k.contains(course)) return true;
        }
        return false;
    }

    /** 取 needle 附近最多 n 个字符当样本（解析失败时用来对症改选择器）。 */
    static String snip(String html, String needle, int n) {
        if (html == null) return "";
        int i = needle == null ? -1 : html.indexOf(needle);
        if (i < 0) return head(html, n);
        int from = Math.max(0, i - n / 3);
        return html.substring(from, Math.min(html.length(), from + n));
    }

    static String head(String html, int n) {
        if (html == null) return "";
        return html.length() <= n ? html : html.substring(0, n);
    }

    static int countOf(String s, String sub) {
        if (s == null || sub == null || sub.isEmpty()) return 0;
        int n = 0, i = 0;
        while ((i = s.indexOf(sub, i)) >= 0) {
            n++;
            i += sub.length();
        }
        return n;
    }

    static String attr(String seg, String regex) {
        Matcher m = Pattern.compile(regex).matcher(seg);
        return m.find() ? m.group(1) : null;
    }

    /** 兜底路径用：从一段 HTML 里猜状态。 */
    static String guessStatus(String seg) {
        String text = stripTags(seg);
        for (String k : DONE_MARKS) {
            if (text.contains(k)) return k;
        }
        for (String k : new String[]{"未交", "未提交", "待提交", "未开始", "进行中"}) {
            if (text.contains(k)) return k;
        }
        return "";
    }

    /** 隐藏域取值，id 大小写不敏感。 */
    static String hiddenCI(String page, String idLower) {
        Matcher m = Pattern.compile("<input([^>]*)>").matcher(page);
        while (m.find()) {
            String tag = m.group(1);
            String id = attr(tag, "id=\"([^\"]*)\"");
            if (id == null || !id.toLowerCase(Locale.US).equals(idLower)) continue;
            String v = attr(tag, "value=\"([^\"]*)\"");
            if (v != null) return v;
        }
        return "";
    }

    /** 按 id 里含某个词找隐藏域（学习通把 workEnc 改名时的兜底）。 */
    static String anyHidden(String page, String mustContain) {
        Matcher m = Pattern.compile("<input([^>]*)>").matcher(page);
        while (m.find()) {
            String tag = m.group(1);
            String id = attr(tag, "id=\"([^\"]*)\"");
            if (id == null || !id.toLowerCase(Locale.US).contains(mustContain)) continue;
            String v = attr(tag, "value=\"([^\"]*)\"");
            if (v != null && !v.isEmpty()) return v;
        }
        return "";
    }

    /**
     * 接口被踢回登录页 / 触发反爬时明确报错。
     * 不这么做的话，登录过期会解析出 0 条，看起来像"全都交了"——那比报错糟得多。
     */
    static void guard(String html) throws NotLoggedIn, Blocked {
        if (html == null) return;
        if (isLoginPage(html) || loginRedirect()) {
            throw new NotLoggedIn("登录态失效（被跳到登录页）");
        }
        if (isBlocked(html)) {
            throw new Blocked("触发学习通反爬（9010）");
        }
    }

    /**
     * 反爬页判定。
     * 上一版直接拿原始 HTML 找 "9010" + "验证码"，结果正常课程页里也可能同时出现这两个串
     * （页面里有签到、人脸核验的文案），34 门课全被误判成反爬。
     * 现在：先看有没有被重定向去 antispider（最硬），再只在「短页面」里做文本判断
     * —— 真正的拦截页很小（几 KB），正常课程页几十上百 KB。
     */
    static boolean isBlocked(String html) {
        if (Http.lastUrl != null && Http.lastUrl.contains("antispider")) return true;
        if (html == null || html.length() > 20000) return false;
        String t = stripTags(html);
        return t.contains("9010") && t.contains("验证码");
    }

    /** 被学习通反爬拦下。单独一类，好让整个扫描立刻停下。 */
    static final class Blocked extends Exception {
        Blocked(String m) {
            super(m);
        }
    }

    /** 登录态没了。单独一类异常，好让上层统一报 NOT_LOGGED_IN。 */
    static final class NotLoggedIn extends Exception {
        NotLoggedIn(String m) {
            super(m);
        }
    }

    /**
     * 判断这一页是不是登录页。
     * 只按「标题含登录」和「登录表单特征」判，不去猜 URL 字符串 ——
     * 已登录页面里也可能出现 passport2 的链接，猜 URL 会把正常页面误判成未登录。
     * 是否被踢去 passport2 由 {@link #loginRedirect()} 单独看最终 URL。
     */
    static boolean isLoginPage(String html) {
        if (html == null || html.isEmpty()) return false;
        String t = titleOf(html);
        if (t.contains("登录")) return true;
        if (html.contains("id=\"loginForm\"")) return true;
        return html.contains("name=\"uname\"") && html.contains("name=\"password\"");
    }

    /** 请求被重定向到 passport2 登录域：未登录的硬信号。 */
    static boolean loginRedirect() {
        String u = Http.lastUrl;
        return u != null && u.contains("passport2.chaoxing.com");
    }

    static String titleOf(String html) {
        if (html == null) return "";
        Matcher m = Pattern.compile("(?is)<title[^>]*>(.*?)</title>").matcher(html);
        return m.find() ? m.group(1).trim() : "";
    }

    /** 取不到页面里的 fid 时，退而从 cookie 里捞。 */
    static String fidFromCookie(String cookie) {
        if (cookie == null) return null;
        Matcher m = Pattern.compile("(?:^|;\\s*)fid=(\\d+)").matcher(cookie);
        return m.find() ? m.group(1) : null;
    }

    /** 给「登录完到底成没成」用的一次性探测。 */
    static boolean checkLoggedIn() {
        try {
            String base = Http.get(URL_BASE);
            return Http.lastCookieLen >= 20 && !isLoginPage(base);
        } catch (Exception e) {
            return false;
        }
    }

    /** 请求之间留点间隔：账号是自己的，别把风控刷出来。 */
    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
