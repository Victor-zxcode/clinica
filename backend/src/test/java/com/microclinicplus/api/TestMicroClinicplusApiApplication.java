package com.microclinicplus.api;

import org.springframework.boot.SpringApplication;

public class TestMicroClinicplusApiApplication {

	public static void main(String[] args) {
		SpringApplication.from(MicroClinicplusApiApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
