package com.securachat.crypto;

/** Ошибка криптографической операции (неверный ключ, повреждённые данные, сбой имитовставки). */
public class CryptoException extends RuntimeException {
    public CryptoException(String message) { super(message); }
    public CryptoException(String message, Throwable cause) { super(message, cause); }
}
