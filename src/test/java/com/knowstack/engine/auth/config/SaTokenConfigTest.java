package com.knowstack.engine.auth.config;

import cn.dev33.satoken.SaManager;
import cn.dev33.satoken.context.SaTokenContext;
import cn.dev33.satoken.dao.SaTokenDao;
import cn.dev33.satoken.dao.SaTokenDaoDefaultImpl;
import cn.dev33.satoken.spring.SaTokenContextForSpringInJakartaServlet;
import com.knowstack.engine.auth.controller.AuthController;
import com.knowstack.engine.auth.service.impl.AuthServiceImpl;
import com.knowstack.engine.business.constant.StaffStatus;
import com.knowstack.engine.business.entity.StaffInfo;
import com.knowstack.engine.business.entity.UserInfo;
import com.knowstack.engine.business.service.StaffInfoService;
import com.knowstack.engine.business.service.UserInfoService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(SpringExtension.class)
@WebAppConfiguration
@ContextConfiguration(classes = SaTokenConfigTest.WebConfig.class)
class SaTokenConfigTest {

    @Autowired private WebApplicationContext context;
    @Autowired private StaffInfoService staffService;
    @Autowired private UserInfoService userService;
    private MockMvc mvc;
    private SaTokenContext previousContext;
    private SaTokenDao previousDao;
    private SaTokenDaoDefaultImpl dao;

    @BeforeEach
    void setUp() {
        previousContext = SaManager.getSaTokenContext();
        previousDao = SaManager.getSaTokenDao();
        dao = new SaTokenDaoDefaultImpl();
        SaManager.setSaTokenContext(new SaTokenContextForSpringInJakartaServlet());
        SaManager.setSaTokenDao(dao);
        reset(staffService, userService);
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @AfterEach
    void tearDown() {
        SaManager.setSaTokenContext(previousContext);
        SaManager.setSaTokenDao(previousDao);
        dao.destroy();
    }

    @Test
    void anonymousUsersCanOpenThePageButCannotReadDocuments() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(forwardedUrl("/index.html"));
        mvc.perform(get("/index.html")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML));
        mvc.perform(get("/api/documents")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
        // 业务方法即使带静态扩展名也必须鉴权。
        mvc.perform(get("/api/private.html")).andExpect(status().isUnauthorized());
        mvc.perform(get("/auth/isLogin")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(false));
    }

    @Test
    void staffLoginCookieAuthorizesRequestsUntilLogout() throws Exception {
        StaffInfo staff = new StaffInfo();
        staff.setId(1L);
        staff.setEmpId("test-staff");
        staff.setName("测试员工");
        staff.setPassword("test-password");
        staff.setStatus(StaffStatus.ON_JOB);
        when(staffService.getOne(any())).thenReturn(staff);

        Cookie token = mvc.perform(post("/auth/staffLogin").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"empId\":\"test-staff\",\"password\":\"test-password\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.userType").value("staff"))
                .andReturn().getResponse().getCookie("satoken");
        assertThat(token).isNotNull();
        mvc.perform(get("/api/documents").cookie(token)).andExpect(status().isOk());
        mvc.perform(post("/auth/logout").cookie(token)).andExpect(status().isOk());
        mvc.perform(get("/api/documents").cookie(token)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
    }

    @Test
    void customerLoginDoesNotGrantStaffDocumentAccess() throws Exception {
        UserInfo customer = new UserInfo();
        customer.setId(2L);
        customer.setPhone("test-customer");
        customer.setPassword("test-password");
        customer.setStatus("ACTIVE");
        when(userService.getOne(any())).thenReturn(customer);

        Cookie token = mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"test-customer\",\"password\":\"test-password\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn().getResponse().getCookie("satoken");
        assertThat(token).isNotNull();
        mvc.perform(get("/api/documents").cookie(token)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Configuration
    @EnableWebMvc
    @Import({SaTokenConfig.class, AuthExceptionHandler.class, AuthController.class,
            AuthServiceImpl.class, ProtectedController.class})
    static class WebConfig implements WebMvcConfigurer {
        @Bean StaffInfoService staffService() { return mock(StaffInfoService.class); }
        @Bean UserInfoService userService() { return mock(UserInfoService.class); }

        @Override
        public void addResourceHandlers(ResourceHandlerRegistry registry) {
            registry.addResourceHandler("/**").addResourceLocations("classpath:/static/");
        }

        @Override
        public void addViewControllers(ViewControllerRegistry registry) {
            registry.addViewController("/").setViewName("forward:/index.html");
        }
    }

    @RestController
    static class ProtectedController {
        @GetMapping({"/api/documents", "/api/private.html"})
        public String documents() { return "[]"; }
    }
}
