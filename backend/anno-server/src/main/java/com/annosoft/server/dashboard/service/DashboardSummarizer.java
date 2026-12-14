package com.annosoft.server.dashboard.service;

import com.annosoft.server.dashboard.model.Panel;
import com.annosoft.server.dashboard.model.PanelFetchResult;

/**
 * 看板汇总领域服务：把抓取结果转成人类可读的一行摘要（纯函数，无状态）。
 * <p>
 * 演示 switch 模式匹配的三层能力：
 * <ol>
 *   <li>对 sealed 类型穷尽匹配——不写 default，漏分支编译报错；</li>
 *   <li>record 解构模式——{@code case Weather(var city, int temp)} 一步完成类型判断 + 解包，零 instanceof、零强转；</li>
 *   <li>嵌套 switch + {@code case null}——外层结果类型、内层面板类型，null 显式成分支而非靠 NPE。</li>
 * </ol>
 * 试着删掉任意一个 case 分支再编译，观察「switch 表达式必须穷尽」的编译错误。
 */
public final class DashboardSummarizer {

    private DashboardSummarizer() {
    }

    public static String summarize(PanelFetchResult result) {
        return switch (result) {
            case PanelFetchResult.Success(var panel, long cost, var thread) -> switch (panel) {
                case Panel.Weather(var city, int temp) -> city + " " + temp + "℃ (" + cost + "ms @" + thread + ")";
                case Panel.News(var headlines) -> headlines.size() + " 条快讯 (" + cost + "ms @" + thread + ")";
                case Panel.Rate(var usd) -> "USD/CNY " + usd + " (" + cost + "ms @" + thread + ")";
            };
            case PanelFetchResult.Failure(var name, var reason) -> name + " 失败: " + reason;
            case null -> "空结果";
        };
    }
}
