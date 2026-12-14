package com.annosoft.onebot.handler;

import com.annosoft.onebot.event.OneBotEvent;

/**
 * OneBot 事件处理器（starter 负责接收、token 校验、解析、分发；业务方实现本接口消化事件）。
 * <p>
 * default 空实现：实现方只覆写自己关心的事件种类；存在多个 handler 时全部按序调用，
 * 单个 handler 抛异常不影响其他 handler（分发处已兜底 catch）。
 */
public interface OneBotHandler {

    default void onPrivateMessage(OneBotEvent.PrivateMessage event) {
    }

    default void onGroupMessage(OneBotEvent.GroupMessage event) {
    }

    default void onOtherEvent(OneBotEvent.Other event) {
    }
}
