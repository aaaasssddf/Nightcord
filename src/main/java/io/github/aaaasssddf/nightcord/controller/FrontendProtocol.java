package io.github.aaaasssddf.nightcord.controller;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 标记需要按前端协议返回参数错误的控制器，常规接口继续使用 ApiExceptionHandler。 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface FrontendProtocol {}
