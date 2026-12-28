package io.github.nhdinhdev03.apistudio.demo.controller;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
@Hidden
public class HomeRedirectController {

    @GetMapping("/")
    public String redirectToStudio() {
        return "redirect:/api-studio";
    }
}
