package com.pickip;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import com.pickip.auth.config.AuthProperties;
import com.pickip.auth.config.WebAuthProperties;
import com.pickip.auth.config.KakaoOAuthProperties;
import com.pickip.platform.config.PlatformProperties;
import com.pickip.platform.config.SlackProperties;
import com.pickip.common.maintenance.MaintenanceProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableConfigurationProperties({AuthProperties.class, WebAuthProperties.class, KakaoOAuthProperties.class,
        PlatformProperties.class, SlackProperties.class, MaintenanceProperties.class})
@EnableScheduling
public class PickipApplication {

	public static void main(String[] args) {
		SpringApplication.run(PickipApplication.class, args);
	}

}
