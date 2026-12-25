package io.github.aaaasssddf.nightcord.storage;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.AliasFor;
import org.springframework.stereotype.Component;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 按 nightcord.storage.type 注册附件存储实现，未选中的适配器不会初始化。 */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Component
@ConditionalOnProperty(name = "nightcord.storage.type")
public @interface AttachmentStorageAdapter {
    /** 与其他适配器区分的配置值，如 local。 */
    @AliasFor(annotation = ConditionalOnProperty.class, attribute = "havingValue")
    String type();

    /** 仅内置本地存储在未指定配置时启用。 */
    @AliasFor(annotation = ConditionalOnProperty.class, attribute = "matchIfMissing")
    boolean matchIfMissing() default false;
}
