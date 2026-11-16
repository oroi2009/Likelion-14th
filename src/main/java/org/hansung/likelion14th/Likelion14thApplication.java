package org.hansung.likelion14th;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

@SpringBootApplication
@EnableJpaAuditing(dateTimeProviderRef = "koreaDateTimeProvider")
public class Likelion14thApplication {

	public static void main(String[] args) {
		SpringApplication.run(Likelion14thApplication.class, args);
	}

}
