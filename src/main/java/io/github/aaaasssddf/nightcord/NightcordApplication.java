package io.github.aaaasssddf.nightcord;

import io.github.aaaasssddf.nightcord.mapper.CommentMapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan(basePackageClasses = CommentMapper.class)
public class NightcordApplication {
    public static void main(String[] args) {
        SpringApplication.run(NightcordApplication.class, args);
    }
}

