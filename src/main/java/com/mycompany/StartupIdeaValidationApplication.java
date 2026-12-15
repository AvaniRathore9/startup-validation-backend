package com.mycompany;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class StartupIdeaValidationApplication {

	public static void main(String[] args) {
		System.clearProperty("javax.net.debug");
		SpringApplication.run(StartupIdeaValidationApplication.class, args);
	}

}
