package tv.ztv.core;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Official page and EPG identifiers, in broadcaster order. No media URLs are stored. */
public final class Channel {
    public enum Network { ZHEJIANG, CCTV }
    public static final List<Channel> ALL = Collections.unmodifiableList(Arrays.asList(
            local("101", "浙江卫视"), local("102", "钱江都市"), local("103", "经济生活"),
            local("104", "教科影视"), local("106", "民生休闲"), local("107", "新闻"),
            local("108", "少儿频道"), local("110", "浙江国际"), local("111", "好易购"),
            local("112", "之江纪录"),
            national("cctv1", "1", "综合"), national("cctv2", "2", "财经"),
            national("cctv3", "3", "综艺"), national("cctv4", "4", "中文国际（亚）"),
            national("cctv5", "5", "体育"), national("cctv5plus", "5+", "体育赛事"),
            national("cctv6", "6", "电影"), national("cctv7", "7", "国防军事"),
            national("cctv8", "8", "电视剧"), national("cctvjilu", "9", "纪录"),
            national("cctv10", "10", "科教"), national("cctv11", "11", "戏曲"),
            national("cctv12", "12", "社会与法"), national("cctv13", "13", "新闻"),
            national("cctvchild", "14", "少儿"), national("cctv15", "15", "音乐"),
            national("cctv16", "16", "奥林匹克"), national("cctv17", "17", "农业农村"),
            national("cctveurope", "4", "中文国际（欧）"),
            national("cctvamerica", "4", "中文国际（美）")
    ));
    public static final int DEFAULT_INDEX = indexOf("106");
    public static final int FIRST_CCTV = indexOf("cctv1");
    static final String CCTV_QUERY = cctvQuery();

    public final String code;
    public final String name;
    public final String number;
    public final String title;
    public final Network network;
    public final String page;

    private Channel(String code, String number, String name, Network network) {
        this.code = code;
        this.number = number;
        this.name = name;
        this.network = network;
        title = isCctv() ? "CCTV-" + number + "  " + name : name;
        page = isCctv() ? "https://tv.cctv.com/live/" + code + "/index.shtml"
                : "https://www.cztv.com/liveTV/" + code;
    }

    private static Channel local(String code, String name) {
        return new Channel(code, "", name, Network.ZHEJIANG);
    }

    private static Channel national(String code, String number, String name) {
        return new Channel(code, number, name, Network.CCTV);
    }

    public boolean isCctv() {
        return network == Network.CCTV;
    }

    public static int indexOf(String code) {
        for (int i = 0; i < ALL.size(); i++) {
            if (ALL.get(i).code.equals(code)) return i;
        }
        return -1;
    }

    public static Channel byCode(String code) {
        int i = indexOf(code);
        if (i < 0) throw new IllegalArgumentException("Unknown channel");
        return ALL.get(i);
    }

    private static String cctvQuery() {
        StringBuilder result = new StringBuilder();
        for (Channel c : ALL) {
            if (!c.isCctv()) continue;
            if (result.length() > 0) result.append(',');
            result.append(c.code);
        }
        return result.toString();
    }
}
