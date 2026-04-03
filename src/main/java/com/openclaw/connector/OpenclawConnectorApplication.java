package com.openclaw.connector;

import com.openclaw.connector.config.OpenClawProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(OpenClawProperties.class)
public class OpenclawConnectorApplication {

  public static void main(String[] args) {
    SpringApplication.run(OpenclawConnectorApplication.class, args);
  }
}
