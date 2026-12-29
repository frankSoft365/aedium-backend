package com.microsoft.aediumbackend.aop;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;
import org.springframework.util.StopWatch;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.UUID;

/**
 * Controller日志生成器
 */
@Slf4j
@Aspect
@Component
public class LogInterceptor {

    @Around("execution(* com.microsoft.aediumbackend.controller.*.*(..))")
    public Object doInterceptor(ProceedingJoinPoint joinPoint) throws Throwable {
        StopWatch stopWatch = new StopWatch();
        stopWatch.start();
        String uuid = UUID.randomUUID().toString();
        Object[] args = joinPoint.getArgs();
        RequestAttributes requestAttributes = RequestContextHolder.getRequestAttributes();
        HttpServletRequest request = requestAttributes instanceof ServletRequestAttributes servletAttributes
                ? servletAttributes.getRequest()
                : null;
        String url = request == null ? "" : request.getRequestURI();
        String remoteHost = request == null ? "" : request.getRemoteAddr();
        String params = isAgentRequest(url)
                ? "[ REDACTED ]"
                : "[ " + StringUtils.join(args, ", ") + " ]";
        log.info("request start : uuid : {} | requestUrl : {} | hostUrl : {} | params : {}", uuid, url, remoteHost, params);
        Object result = joinPoint.proceed();
        stopWatch.stop();
        long totalTimeMillis = stopWatch.getTotalTimeMillis();
        log.info("request end : uuid : {} | requestUrl : {} | costTime : {}ms", uuid, url, totalTimeMillis);
        return result;
    }

    private boolean isAgentRequest(String url) {
        return url != null && (url.startsWith("/agent/") || "/agent".equals(url));
    }
}
