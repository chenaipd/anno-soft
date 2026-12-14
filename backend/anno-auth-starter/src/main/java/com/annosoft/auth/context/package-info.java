/**
 * 当前用户上下文包。
 * <p>
 * {@code @NullMarked}（JSpecify 1.0，Spring Framework 7 全库采用同套空安全注释体系）：
 * 包内所有类型参数、参数、返回值默认非 null，可空处必须显式标 {@code @Nullable}——
 * 编译器/IDE（IntelliJ 已支持 JSpecify 推断）会把「UserContext.getUsername() 未判空就使用」标成警告。
 */
@NullMarked
package com.annosoft.auth.context;

import org.jspecify.annotations.NullMarked;
