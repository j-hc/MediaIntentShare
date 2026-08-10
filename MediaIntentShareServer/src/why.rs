#[cfg(not(debug_assertions))]
#[macro_export]
macro_rules! comptime_unreachable {
    ($message:literal) => {{
        unsafe extern "C" {
            #[link_name = concat!("LINK_ERROR__", stringify!($message))]
            fn __some_symbol_that_does_next_exist();
        }
        unsafe {
            __some_symbol_that_does_next_exist();
        }
        unsafe { core::hint::unreachable_unchecked() }
    }};
    () => {{
        unsafe extern "C" {
            fn __some_symbol_that_does_next_exist();
        }
        unsafe {
            __some_symbol_that_does_next_exist();
        }
        unsafe { core::hint::unreachable_unchecked() }
    }};
}

#[cfg(debug_assertions)]
#[macro_export]
macro_rules! comptime_unreachable {
    ($message:ident) => {{ unreachable!($message) }};
    () => {{ unreachable!() }};
}
