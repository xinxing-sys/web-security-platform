package com.websecurity.platform;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class WebSecurityPlatformApplication {

	public static void main(String[] args) {

		SpringApplication.run(
				WebSecurityPlatformApplication.class,
				args
		);
	}
}