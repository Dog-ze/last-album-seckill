package com.album.last.common;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
public final class PageLimits {
    private PageLimits() {}
    public static PageRequest of(int page, int size) {
        if (page < 0 || page > 100000 || size < 1 || size > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "分页参数无效，每页最多100条");
        return PageRequest.of(page, size, Sort.by("id"));
    }
}
