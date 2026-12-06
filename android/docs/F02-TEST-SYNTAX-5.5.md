# F02 CI follow-up

Run 47493122140: web passed, Android stopped during npm test because an apostrophe in a new session-accounting test title was unescaped. This prevented execution of the entire portfolio5 test module. Other 515 tests passed; this is not a successful portfolio regression. Correct the test title delimiter without changing calculations or weakening assertions. Re-run integrated CI.
