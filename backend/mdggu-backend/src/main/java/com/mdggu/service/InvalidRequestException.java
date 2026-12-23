package com.mdggu.service;

/**
 * 사용자에게 그대로 보여도 되는 입력 오류. 메시지는 이 코드가 직접 쓴 문장만 담는다.
 * 라이브러리 예외의 메시지는 내부 정보를 담을 수 있어서 응답에 싣지 않는다.
 */
public class InvalidRequestException extends IllegalArgumentException {
    public InvalidRequestException(String message) {
        super(message);
    }
}
