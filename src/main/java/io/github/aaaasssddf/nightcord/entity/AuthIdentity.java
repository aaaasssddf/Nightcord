package io.github.aaaasssddf.nightcord.entity;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** 游客和外部用户的身份信息与会话使用的用户资料分开处理。 */
public sealed interface AuthIdentity {
    record Guest(String nickname, String email, String website) implements AuthIdentity {}

    record Member(Account account, long version) {}

    /** 使用身份提供方签发的稳定标识关联用户，不以邮箱或显示名作为关联依据。 */
    record External(String issuer, String subject) implements AuthIdentity {
        public External {
            if (issuer == null || issuer.isBlank() || issuer.length() > 1024
                    || subject == null || subject.isBlank() || subject.length() > 255
                    || issuer.indexOf(0) >= 0 || subject.indexOf(0) >= 0) {
                throw invalidExternal();
            }
        }
    }

    static ResponseStatusException invalidExternal() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid external identity");
    }
}
