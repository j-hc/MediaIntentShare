#[cfg(not(windows))]
#[macro_export]
macro_rules! log {
    ($($arg:tt)*) => {{
        println!(
            "\x1b[1;34m[INFO]\x1b[0m {}",
            format_args!($($arg)*)
        );
    }};
}

#[cfg(not(windows))]
#[macro_export]
macro_rules! loge {
    ($($arg:tt)*) => {{
        eprintln!(
            "\x1b[1;31m[ERROR] {}\x1b[0m",
            format_args!($($arg)*)
        );
    }};
}

#[cfg(windows)]
#[macro_export]
macro_rules! log {
    ($($arg:tt)*) => {{
        println!("[INFO] {}", format_args!($($arg)*));
    }};
}

#[cfg(windows)]
#[macro_export]
macro_rules! loge {
    ($($arg:tt)*) => {{
        eprintln!("[ERROR] {}", format_args!($($arg)*));
    }};
}
