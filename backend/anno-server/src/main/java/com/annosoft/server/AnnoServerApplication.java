package com.annosoft.server;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * @ConfigurationPropertiesScan 扫描注册 @ConfigurationProperties（如 GroupChatProperties，
 * record 构造器绑定风格不带 @Component，必须靠本注解或 @EnableConfigurationProperties 注册）；
 * @EnableScheduling 驱动 BotProactiveSpeaker 的主动说话定时任务
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class AnnoServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(AnnoServerApplication.class, args);
    }
}
