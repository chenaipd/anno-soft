package com.annosoft.server.dashboard.model;

import java.util.List;

/**
 * 看板面板（sealed 领域模型）。
 * <p>
 * sealed 接口把「面板的种类」封闭为有限集合——编译器知道全部子类型，
 * 因而对它做 switch 时不写 default 也能通过编译（穷尽性检查）；
 * 将来新增面板种类（如 Stock 行情面板），所有消费它的 switch 会立刻编译报错，
 * 编译器替我们找出所有需要同步修改的地方——这就是 sealed 的核心回报。
 * <p>
 * 内嵌 record 自动实现外围接口，一个文件表达完整的代数类型；
 * 领域模型保持纯 Java、零 Spring 依赖。
 */
public sealed interface Panel {

    /**
     * 天气面板
     */
    record Weather(String city, int temperatureC) implements Panel {
    }

    /**
     * 快讯面板
     */
    record News(List<String> headlines) implements Panel {
    }

    /**
     * 汇率面板
     */
    record Rate(String usdCny) implements Panel {
    }
}
