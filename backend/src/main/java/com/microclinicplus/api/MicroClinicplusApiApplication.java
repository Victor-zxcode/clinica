package com.microclinicplus.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class MicroClinicplusApiApplication {

	public static void main(String[] args) {
		SpringApplication.run(MicroClinicplusApiApplication.class, args);
	}

}
