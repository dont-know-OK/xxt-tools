package com.ddl.app;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.regex.Matcher;

/**
 * 解析层自测：不联网、不碰 Android，只验证正则和纯函数。
 * 这些正则一旦写错，App 会永远显示空的，而且手机上没法排查 —— 所以单独跑一遍。
 */
public class SelfTest {

    private static int pass = 0, fail = 0;
    private static java.io.PrintStream O = System.out;

    private static void p(String s) {
        System.out.println(s);
        if (O != System.out) O.println(s);
    }

    private static void ok(String name, boolean cond) {
        if (cond) {
            pass++;
            p("  PASS  " + name);
        } else {
            fail++;
            p("  FAIL  " + name);
        }
    }

    public static void main(String[] args) {
        try {
            O = new java.io.PrintStream("test/result.txt", "UTF-8");
        } catch (Exception ignored) {
        }
        p("== 学习通解析层自测 ==");

        // 0) 触发 Xxt 类初始化：15 个 Pattern 必须全部编译通过
        ok("正则全部编译通过", Xxt.P_COURSE_LINK != null && Xxt.P_QUIZ_WORD != null);

        // 1) 课程列表：同时覆盖 &amp; 和裸 & 两种写法
        String courselist =
                "<div class=\"course\"><a href=\"https://mooc1.chaoxing.com/visit/stucoursemiddle"
                        + "?courseid=249960862&amp;clazzid=114772174&amp;cpi=362248602&amp;ismooc2=1&v=2\">x</a>"
                        + "<span class=\"course-name\" title=\"数字电路\">数字电路</span>"
                        + "<p class=\"line2 color3\" title=\"张老师\">张老师</p></div>"
                        + "<div class=\"course\"><a href=\"https://mooc1.chaoxing.com/visit/stucoursemiddle"
                        + "?courseid=111&clazzid=222&cpi=333\">y</a>"
                        + "<span class=\"course-name\" title=\"信号与系统\">信号与系统</span></div>";
        List<Xxt.Course> cs = Xxt.parseCourses(courselist);
        ok("课程数 = 2", cs.size() == 2);
        ok("第 1 门课名", cs.size() > 0 && "数字电路".equals(cs.get(0).name));
        ok("第 1 门三个 id", cs.size() > 0
                && "249960862".equals(cs.get(0).courseid)
                && "114772174".equals(cs.get(0).clazzid)
                && "362248602".equals(cs.get(0).cpi));
        ok("第 1 门老师", cs.size() > 0 && "张老师".equals(cs.get(0).teacher));
        ok("第 2 门课名", cs.size() > 1 && "信号与系统".equals(cs.get(1).name));
        ok("第 2 门 id", cs.size() > 1 && "111".equals(cs.get(1).courseid));

        // 2) 隐藏域：id 在前 / value 在前 两种属性顺序
        String mid = "<input type=\"hidden\" id=\"enc\" value=\"E1\"/>"
                + "<input id=\"openc\" type=\"hidden\" value=\"O1\"/>"
                + "<input value=\"W1\" id=\"workEnc\"/>";
        ok("hidden enc", "E1".equals(Xxt.hidden(mid, "enc")));
        ok("hidden openc", "O1".equals(Xxt.hidden(mid, "openc")));
        ok("hidden workEnc（value 在前）", "W1".equals(Xxt.hidden(mid, "workEnc")));

        // 3) 作业列表
        String work = "<ul>"
                + "<li onclick=\"goTask(this);\" data=\"https%3A%2F%2Fa.com%2Fw%3Fx%3D1\">"
                + "<p class=\"overHidden2 fl\">实验4 整体调试</p>"
                + "<p class=\"status fl\">待提交</p></li>"
                + "<li onclick=\"goTask(this);\" data=\"https%3A%2F%2Fb.com%2Fw\">"
                + "<p class=\"overHidden2 fl\">实验3</p>"
                + "<p class=\"status fl\">已完成</p></li>"
                + "</ul>";
        Matcher wm = Xxt.P_WORK_ITEM.matcher(work);
        int n = 0;
        String t1 = null, s1 = null;
        while (wm.find()) {
            n++;
            if (n == 1) {
                t1 = Xxt.unescape(wm.group(2)).trim();
                s1 = Xxt.unescape(wm.group(3)).trim();
            }
        }
        ok("作业条目 = 2", n == 2);
        ok("作业标题", "实验4 整体调试".equals(t1));
        ok("作业状态", "待提交".equals(s1));
        ok("未交判定", !Xxt.isDone(s1));
        ok("已交判定", Xxt.isDone("已完成") && Xxt.isDone("待批阅") && Xxt.isDone("已批改"));
        ok("交了的不会被当未交", !Xxt.isDone("待提交"));

        // 4) 作业详情里的截止时间（只有 MM-DD HH:MM，没有年份）
        String detail = "<html><head><title>作业详情</title></head><body><div>作业详情 实验4 整体调试 "
                + "题量: 1 满分: 100 作答时间: 06-21 18:51 至 07-01 18:51 智能分析 68 分</div></body></html>";
        String text = Xxt.stripTags(detail);
        Matcher dm = Xxt.P_AUTH_TIME.matcher(text);
        boolean matched = dm.find();
        ok("截止时间能匹配", matched);
        ok("取的是「至」后面那个", matched && "07-01 18:51".equals(dm.group(2).trim()));
        long ms = Xxt.parseMonthDay("07-01 18:51");
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        ok("补年份后月日时分正确", ms > 0
                && c.get(Calendar.MONTH) == 6
                && c.get(Calendar.DAY_OF_MONTH) == 1
                && c.get(Calendar.HOUR_OF_DAY) == 18
                && c.get(Calendar.MINUTE) == 51);

        // 5) 章节小节 + 单元测验识别
        String ch = "<ul><li><div class=\"chapter_item\" title=\"1.1 第一单元测验\">"
                + "<span class=\"catalog_sbar\">1.1</span>"
                + "<span class=\"catalog_points_yi\">2</span></div></li>"
                + "<li><div class=\"chapter_item\" title=\"1.2 绪论视频\">"
                + "<span class=\"catalog_sbar\">1.2</span>"
                + "<span class=\"catalog_points_yi\">1</span></div></li></ul>";
        Matcher sm = Xxt.P_SECTION.matcher(ch);
        ok("小节能匹配", sm.find());
        String secTitle = sm.group(1);
        ok("小节标题", "1.1 第一单元测验".equals(secTitle));
        int end = ch.indexOf("</li>", sm.start());
        String seg = ch.substring(sm.start(), end);
        Matcher sb = Xxt.P_SBAR.matcher(seg);
        ok("小节编号", sb.find() && "1.1".equals(sb.group(1)));
        Matcher pd = Xxt.P_PENDING.matcher(seg);
        ok("待完成任务点数", pd.find() && "2".equals(pd.group(1)));
        ok("认出这是测验", Xxt.P_QUIZ_WORD.matcher(secTitle).find());
        ok("视频小节不算测验", !Xxt.P_QUIZ_WORD.matcher("1.2 绪论视频").find());

        // 6) 考试表
        String exam = "<table><tr class=\"dataTr\"><td>1</td><td>期中考试</td>"
                + "<td>2026-12-01 19:00 至 2026-12-01 21:00</td><td>120</td>"
                + "<td>未开始</td><td>未作答</td><td></td><td>线上</td><td>-</td></tr></table>";
        Matcher em = Xxt.P_EXAM_ROW.matcher(exam);
        ok("考试行能匹配", em.find());
        List<String> tds = new ArrayList<>();
        Matcher tm = Xxt.P_TD.matcher(em.group(1));
        while (tm.find()) tds.add(Xxt.stripTags(tm.group(1)).trim());
        ok("考试列数 = 9", tds.size() == 9);
        ok("考试名称在第 2 列", tds.size() > 1 && "期中考试".equals(tds.get(1)));
        ok("考试时间在第 3 列", tds.size() > 2 && tds.get(2).startsWith("2026-12-01 19:00"));

        // 7) 实体还原
        ok("实体还原", "A&B\"C".equals(Xxt.unescape("A&amp;B&quot;C")));
        ok("数字实体", "中".equals(Xxt.unescape("&#20013;")));
        ok("去标签", "作答时间: 07-01 18:51".equals(
                Xxt.stripTags("<b>作答时间:</b> 07-01 <i>18:51</i>")));

        p("\n结果: " + pass + " 通过 / " + fail + " 失败");
        if (O != System.out) O.close();
        if (fail > 0) System.exit(1);
    }
}
