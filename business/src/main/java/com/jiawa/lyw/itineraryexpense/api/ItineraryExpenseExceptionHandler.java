package com.jiawa.lyw.itineraryexpense.api;

import com.jiawa.lyw.identity.domain.IdentityException;
import com.jiawa.lyw.itinerary.domain.ItineraryException;
import com.jiawa.lyw.itineraryexpense.domain.ExpenseException;
import com.jiawa.lyw.resp.CommonResp;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = ItineraryExpenseController.class)
public class ItineraryExpenseExceptionHandler {
    @ExceptionHandler(ExpenseException.class)
    public ResponseEntity<CommonResp<ItineraryExpenseHttpModels.ErrorContent>> expenseFailure(ExpenseException error) {
        int status = switch (error.error()) {
            case EXPENSE_NOT_FOUND -> 404;
            case IDEMPOTENCY_CONFLICT, EXPENSE_ALREADY_CORRECTED -> 409;
            default -> 400;
        };
        return failure(status, error.error().name(), error.getMessage());
    }

    @ExceptionHandler(ItineraryException.class)
    public ResponseEntity<CommonResp<ItineraryExpenseHttpModels.ErrorContent>> inaccessible() {
        return failure(404, "ITINERARY_NOT_FOUND", "行程不存在");
    }

    @ExceptionHandler(IdentityException.class)
    public ResponseEntity<CommonResp<ItineraryExpenseHttpModels.ErrorContent>> unauthenticated() {
        return failure(401, null, "请先登录");
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<CommonResp<ItineraryExpenseHttpModels.ErrorContent>> invalidRequest() {
        return failure(400, "INVALID_EXPENSE", "费用信息无效");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<CommonResp<ItineraryExpenseHttpModels.ErrorContent>> unavailable() {
        return failure(500, null, "费用服务暂时不可用，请稍后重试");
    }

    private static ResponseEntity<CommonResp<ItineraryExpenseHttpModels.ErrorContent>> failure(
            int status, String code, String message) {
        var response = new CommonResp<>(new ItineraryExpenseHttpModels.ErrorContent(code));
        response.setSuccess(false);
        response.setMessage(message);
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(response);
    }
}
