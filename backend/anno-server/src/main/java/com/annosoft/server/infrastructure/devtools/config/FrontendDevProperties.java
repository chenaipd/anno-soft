package com.annosoft.server.infrastructure.devtools.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * 前端 dev server 自动拉起配置，前缀 anno.frontend.autostart（纯开发期便利，默认关）。
 * 后端就绪后幂等拉起 npm run dev：端口已活跳过、frontend 目录不存在（jar 部署）跳过；
 * 孤儿化进程不随后端/IDE 停止被杀，与 NapCat/GPT-SoVITS 自动拉起同语义。
 *
 * @param enabled             是否随后端启动拉起前端 dev server（生产打包不应开启）
 * @param command             npm 可执行文件绝对路径——IDEA 从 Dock 启动不继承 shell PATH，
 *                            裸 "npm" 找不到；拉起时会自动把 command 所在目录补进子进程 PATH
 *                            （npm 是 env node  shebang 脚本，vite 也要找 node）
 * @param args                启动参数（默认 run dev -- --host 127.0.0.1：强制 vite 绑 IPv4 回环——
 *                            默认 localhost 在 Node 17+ 只绑 [::1]，本机进程级透明代理会劫持
 *                            Java 到 IPv6 回环的请求致探测超时，IPv4 回环直连已验证不受影响）
 * @param workingDir          前端工程目录（相对进程工作目录，即项目根下的 frontend）
 * @param port                dev server 端口（幂等探测 + 就绪探测用）
 * @param readyTimeoutSeconds 就绪等待超时（秒）：超时只告警不影响后端
 */
@ConfigurationProperties(prefix = "anno.frontend.autostart")
public record FrontendDevProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("/opt/homebrew/bin/npm") String command,
        @DefaultValue({"run", "dev", "--", "--host", "127.0.0.1"}) List<String> args,
        @DefaultValue("frontend") String workingDir,
        @DefaultValue("5173") int port,
        @DefaultValue("60") int readyTimeoutSeconds) {
}