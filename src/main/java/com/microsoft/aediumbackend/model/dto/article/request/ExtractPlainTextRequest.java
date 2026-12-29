package com.microsoft.aediumbackend.model.dto.article.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ExtractPlainTextRequest {
    @NotBlank(message = "文章json字符串不能为空")
    private String jsonString;
}
