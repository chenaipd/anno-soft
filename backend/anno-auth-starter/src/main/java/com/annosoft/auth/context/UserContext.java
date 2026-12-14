package com.annosoft.auth.context;

import org.jspecify.annotations.Nullable;

/**
 * 当前用户上下文（基于 ThreadLocal），由 AuthInterceptor 在请求进入时填充、结束时清理。
 * 包级 {@code @NullMarked} 下：get() 的返回值必须显式标 @Nullable（未登录时为 null），
 * 这也把「调用方必须判空」变成了 IDE 可检查的契约。
 */
public final class UserContext {

    private static final ThreadLocal<UserInfo> HOLDER = new ThreadLocal<>();

    private UserContext() {
    }

    public static void set(UserInfo user) {
        HOLDER.set(user);
    }

    public static @Nullable UserInfo get() {
        return HOLDER.get();
    }

    public static @Nullable Long getUserId() {
        UserInfo user = HOLDER.get();
        return user == null ? null : user.userId();
    }

    public static @Nullable String getUsername() {
        UserInfo user = HOLDER.get();
        return user == null ? null : user.username();
    }

    public static void clear() {
        HOLDER.remove();
    }
}
