package com.clinic;

import org.springframework.boot.SpringApplication;
import com.clinic.delivery.ClinicBootstrap;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class ClinicBackendApplication {

	public static void main(String[] args) {
		if (args.length > 0 && "--initialize-clinic".equals(args[0])) {
			ClinicBootstrap.run(args);
			return;
		}
		SpringApplication.run(ClinicBackendApplication.class, args);
	}

}
