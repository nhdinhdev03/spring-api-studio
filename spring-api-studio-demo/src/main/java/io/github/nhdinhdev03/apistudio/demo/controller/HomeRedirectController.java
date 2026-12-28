package io.github.nhdinhdev03.apistudio.demo.controller;

import io.github.nhdinhdev03.apistudio.autoconfigure.ApiStudioProperties;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
@Hidden
public class HomeRedirectController {

    private final ObjectProvider<ApiStudioProperties> studioPropertiesProvider;

    public HomeRedirectController(ObjectProvider<ApiStudioProperties> studioPropertiesProvider) {
        this.studioPropertiesProvider = studioPropertiesProvider;
    }

    @GetMapping("/")
    public String redirectToStudio() {
        ApiStudioProperties props = studioPropertiesProvider.getIfAvailable();
        String path = props != null ? props.normalizedPath() : ApiStudioProperties.DEFAULT_PATH;
        return "redirect:" + path;
    }
}
