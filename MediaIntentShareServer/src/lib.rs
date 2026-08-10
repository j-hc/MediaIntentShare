mod log;
mod media;
mod why;

#[derive(Debug)]
pub struct IntentUri<'a> {
    pub data_uri: &'a str,
    pub extras: HashMap<&'a str, String>,
}

impl<'a> IntentUri<'a> {
    pub fn parse(input: &'a str) -> Option<Self> {
        let (data_uri, intent) = input.split_once("#Intent;")?;

        let mut extras = HashMap::<&'a str, String>::new();
        for field in intent.split(';') {
            if let Some((mut key, value)) = field.split_once('=') {
                let value = urlencoding::decode(value).unwrap_or_else(|_| value.into());
                // ignore types (B., i., S. etc.)
                if key.as_bytes()[1] == b'.' {
                    key = &key[2..];
                }
                let value = value.into_owned().replace('+', " ");
                extras.insert(key, value);
            } else {
                if field != "end" {
                    extras.insert(field, String::new());
                }
            }
        }

        Some(Self { data_uri, extras })
    }
}

#[derive(Debug)]
pub struct MaybeErr(pub Option<Box<dyn Error>>);

impl<E> From<E> for MaybeErr
where
    E: Error + 'static,
{
    fn from(err: E) -> Self {
        Self(Some(Box::new(err)))
    }
}

impl MaybeErr {
    pub fn none<T>() -> Result<T, Self> {
        Err(Self(None))
    }

    pub fn from<T, E: Error + 'static>(e: E) -> Result<T, Self> {
        Err(Self(Some(e.into())))
    }

    pub fn str<T>(str: &str) -> Result<T, Self> {
        Err(Self(Some(str.into())))
    }
}

impl Display for MaybeErr {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        Debug::fmt(self, f)
    }
}

pub use media::{MediaControl, MediaControlApi, MediaControlError};
use std::{
    collections::HashMap,
    error::Error,
    fmt::{Debug, Display},
};
