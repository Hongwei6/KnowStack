package com.knowstack.engine.auth.config;

import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.router.SaRouter;
import cn.dev33.satoken.stp.StpUtil;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.ResourceHttpRequestHandler;

/**
 * Sa-Token 配置：注册全局拦截器，对除登录、静态资源外的所有接口进行登录校验
 */
@Configuration
public class SaTokenConfig implements WebMvcConfigurer {

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new SaInterceptor(handler -> {
            // 仅放行真实的静态资源处理器，不能按扩展名绕过业务接口鉴权。
            if (handler instanceof ResourceHttpRequestHandler) return;
            // 全局登录校验（排除无需登录的路径和静态资源）
            SaRouter.match("/**")
                    .notMatch("/", "/error")
                    .notMatch("/auth/**")
                    .notMatch("/dingtalk/**")
                    .notMatch("/druid/**")
                    .check(r -> StpUtil.checkLogin());

            // 文档及问答缓存管理路由需要员工登录（通过 loginId 前缀识别员工身份）
            SaRouter.match("/api/documents/**", "/api/document/**", "/api/segment/**", "/api/qa-cache/**")
                    .check(r -> {
                        StpUtil.checkLogin();
                        String loginId = StpUtil.getLoginIdAsString();
                        if (!loginId.startsWith("staff_")) {
                            throw new NotPermissionException("需要员工登录");
                        }
                    });
        })).addPathPatterns("/**");
    }

}
