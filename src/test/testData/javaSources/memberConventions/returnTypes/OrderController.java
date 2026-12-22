package com.example.api;

@com.example.RestController
class OrderController {
    @com.example.RequestMapping com.example.ResponseEntity<String> direct() { return null; }
    @com.example.GetMapping com.example.ResponseEntity<String> composed() { return null; }
    @com.example.GetMapping com.example.WrongResponse mismatch() { return null; }
    @com.example.GetMapping void noContent() {}
    @com.example.GetMapping int status() { return 200; }
    @com.example.GetMapping String[] array() { return null; }
    @com.example.GetMapping com.other.ResponseEntity<String> sameSimpleName() { return null; }
}
