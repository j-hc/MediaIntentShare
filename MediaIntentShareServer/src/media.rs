pub use platform::{MediaControl, MediaControlError};
use std::time::Duration;

pub trait MediaControlApi {
    type MediaControlError;

    fn set_volume(&self, vol: f64) -> Result<(), Self::MediaControlError>;
    fn set_position_percent(&self, p: u8) -> Result<(), MediaControlError>;
    fn set_position(&self, t: Duration) -> Result<(), Self::MediaControlError>;
    fn seek_backwards(&self, t: Duration) -> Result<(), Self::MediaControlError>;
    fn seek_forwards(&self, t: Duration) -> Result<(), Self::MediaControlError>;
    fn pause(&self) -> Result<(), Self::MediaControlError>;
    fn play(&self) -> Result<(), Self::MediaControlError>;
    fn stop(&self) -> Result<(), Self::MediaControlError>;
}

impl std::fmt::Display for MediaControlError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        std::fmt::Debug::fmt(self, f)
    }
}

#[cfg(target_os = "linux")]
mod platform {
    use crate::media::MediaControlApi;
    use mpris::{DBusError, FindingError};
    use std::{error::Error, time::Duration};

    #[derive(Debug)]
    pub enum MediaControlError {
        PlayerNotFound(FindingError),
        ProtocolError(DBusError),
        DataNotAvailable,
    }

    impl From<FindingError> for MediaControlError {
        fn from(value: FindingError) -> Self {
            Self::PlayerNotFound(value)
        }
    }

    impl From<DBusError> for MediaControlError {
        fn from(value: DBusError) -> Self {
            Self::ProtocolError(value)
        }
    }

    impl Error for MediaControlError {
        fn source(&self) -> Option<&(dyn Error + 'static)> {
            let e = match self {
                MediaControlError::PlayerNotFound(finding_error) => finding_error as &dyn Error,
                MediaControlError::ProtocolError(dbus_error) => dbus_error as &dyn Error,
                MediaControlError::DataNotAvailable => self as &dyn Error,
            };
            Some(e)
        }

        fn cause(&self) -> Option<&dyn Error> {
            self.source()
        }
    }

    pub struct MediaControl {
        player_finder: mpris::PlayerFinder,
    }

    impl MediaControlApi for MediaControl {
        type MediaControlError = MediaControlError;

        fn set_position_percent(&self, percent: u8) -> Result<(), MediaControlError> {
            let p = self.player_finder.find_active()?;
            let metadata = p.get_metadata()?;
            let Some(dur) = metadata.length() else {
                return Err(MediaControlError::DataNotAvailable);
            };
            let Some(track_id) = metadata.track_id() else {
                return Err(MediaControlError::DataNotAvailable);
            };
            let pos = dur.as_secs() * percent as u64 / 100;
            p.set_position(track_id, &Duration::from_secs(pos))?;
            Ok(())
        }

        fn set_position(&self, t: Duration) -> Result<(), MediaControlError> {
            let p = self.player_finder.find_active()?;
            let Some(track_id) = p.get_metadata()?.track_id() else {
                return Err(MediaControlError::DataNotAvailable);
            };
            p.set_position(track_id, &t)?;
            Ok(())
        }

        fn set_volume(&self, vol: f64) -> Result<(), MediaControlError> {
            self.player_finder.find_active()?.set_volume(vol)?;
            Ok(())
        }
        fn seek_backwards(&self, t: Duration) -> Result<(), MediaControlError> {
            self.player_finder.find_active()?.seek_forwards(&t)?;
            Ok(())
        }
        fn seek_forwards(&self, t: Duration) -> Result<(), MediaControlError> {
            self.player_finder.find_active()?.seek_backwards(&t)?;
            Ok(())
        }
        fn pause(&self) -> Result<(), MediaControlError> {
            self.player_finder.find_active()?.pause()?;
            Ok(())
        }
        fn play(&self) -> Result<(), MediaControlError> {
            self.player_finder.find_active()?.play()?;
            Ok(())
        }
        fn stop(&self) -> Result<(), MediaControlError> {
            self.player_finder.find_active()?.stop()?;
            Ok(())
        }
    }

    impl MediaControl {
        pub fn new() -> Result<Self, DBusError> {
            use mpris::PlayerFinder;

            Ok(Self {
                player_finder: PlayerFinder::new()?,
            })
        }
    }
}

// windows is not supported yet
#[cfg(target_os = "windows")]
pub mod platform {
    #![allow(unused)]

    use crate::MediaControlApi;

    pub struct MediaControl {}

    impl MediaControl {
        pub fn new() -> Result<Self, ()> {
            Ok(Self {})
        }
    }

    type MediaControlError = ();

    impl MediaControlApi for MediaControl {
        type MediaControlError = MediaControlError;

        fn set_volume(&self, _vol: f64) -> Result<(), Self::MediaControlError> {
            Ok(())
        }

        fn seek_backwards(&self, _t: std::time::Duration) -> Result<(), Self::MediaControlError> {
            Ok(())
        }

        fn seek_forwards(&self, _t: std::time::Duration) -> Result<(), Self::MediaControlError> {
            Ok(())
        }

        fn pause(&self) -> Result<(), Self::MediaControlError> {
            Ok(())
        }

        fn play(&self) -> Result<(), Self::MediaControlError> {
            Ok(())
        }

        fn stop(&self) -> Result<(), Self::MediaControlError> {
            Ok(())
        }

        fn set_position_percent(&self, p: u8) -> Result<(), super::MediaControlError> {
            Ok(())
        }

        fn set_position(&self, t: std::time::Duration) -> Result<(), Self::MediaControlError> {
            Ok(())
        }
    }
}
