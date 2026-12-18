package com.fuel.admin.users;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.fuel.admin.now.Range;
import com.fuel.admin.users.UsersDtos.UsersResponse;

@RestController
@RequestMapping("/api/v1/users")
public class UsersController {

    private final UsersService users;
    private final com.fuel.admin.config.ShortCache cache;

    private final UserDetailService detail;

    public UsersController(UsersService users, com.fuel.admin.config.ShortCache cache, UserDetailService detail) {
        this.detail = detail;
        this.cache = cache;
        this.users = users;
    }

    @GetMapping
    public UsersResponse users(@RequestParam(defaultValue = "7d") String range) {
        return cache.get("users:" + range, () -> users.users(Range.parse(range)));
    }

    @GetMapping("/{id}")
    public com.fuel.admin.users.UserDetailDtos.UserDetail detail(@org.springframework.web.bind.annotation.PathVariable java.util.UUID id) {
        return detail.detail(id);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    void badRange() {
    }
}
