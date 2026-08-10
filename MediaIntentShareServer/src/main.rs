struct ClientState {
    stream: TcpStream,
    buf: Vec<u8>,
    mpv: Option<Child>,
    volume: u32,
    mpv_path: &'static str,
}

struct CmdMsg<'a> {
    cmd: u32,
    data: &'a str,
}

impl ClientState {
    fn new(stream: TcpStream, mpv_path: &'static str) -> Self {
        Self {
            stream,
            buf: Vec::new(),
            mpv: None,
            volume: 50,
            mpv_path,
        }
    }

    fn run_looper(&mut self, media_control: &MediaControl) {
        loop {
            match self.handle_client(media_control) {
                Ok(true) => continue,
                Ok(false) => {
                    log!("Disconnect\n");
                    break;
                }
                Err(e) => {
                    if e.is::<io::Error>() {
                        loge!("Disconnect: '{e:?}'\n");
                        break;
                    } else {
                        loge!("Error: '{e:?}'\n");
                    }
                }
            }
        }
    }

    fn handle_client(&mut self, media_control: &MediaControl) -> Result<bool, Box<dyn Error>> {
        let msg = read_msg(&self.stream, &mut self.buf)?;
        match msg.cmd {
            c @ (0 | 1) => {
                let intent_uri = match c {
                    0 => {
                        log!("cmd manual send: {}", msg.data);
                        IntentUri {
                            data_uri: msg.data,
                            extras: HashMap::default(),
                        }
                    }
                    1 => {
                        let Some(uri) = IntentUri::parse(msg.data) else {
                            loge!("Could not parse uri: '{}'", msg.data);
                            return Ok(false);
                        };
                        uri
                    }
                    _ => comptime_unreachable!(),
                };
                // log!("uri: {:#?}", intent_uri);

                let mut mpv_cmd = mpv_command(&intent_uri, self.volume, self.mpv_path);
                log!("Mpv command: {:#?}", mpv_cmd.get_args());
                match mpv_cmd.spawn() {
                    Ok(mpv) => {
                        if let Some(prev_mpv) = self.mpv.as_mut() {
                            log!("Killing previous mpv");
                            let _ = prev_mpv.kill().inspect_err(|e| {
                                loge!("Error: {e}");
                            });
                        }
                        self.mpv.replace(mpv);
                        log!("Spawned mpv");
                    }
                    Err(e) => {
                        loge!("Error spawning mpv: {:#?}", e)
                    }
                };
            }
            2 => {
                log!("CMD_VOLUME {}", msg.data);
                self.volume = msg.data.parse::<u32>()?;
                media_control.set_volume(self.volume as f64 / 100.0)?;
            }
            3 => {
                log!("CMD_SEEK_FORWARD");
                media_control.seek_forwards(Duration::from_secs(5))?;
            }
            4 => {
                log!("CMD_SEEK_BACKWARD");
                media_control.seek_backwards(Duration::from_secs(5))?;
            }
            5 => {
                log!("CMD_PAUSE");
                media_control.pause()?;
            }
            6 => {
                log!("CMD_RESUME");
                media_control.play()?;
            }
            7 => {
                log!("CMD_STOP");
                media_control.stop()?;
            }
            8 => {
                log!("CMD_SEEK_TO");
                let t = msg.data.parse::<u64>()?;
                media_control.set_position(Duration::from_secs(t))?;
            }
            9 => {
                log!("CMD_SEEK_PERCENT");
                let p = msg.data.parse::<u8>()?;
                media_control.set_position_percent(p)?;
            }
            c => {
                loge!("Unexpected cmd {c}");
                return Ok(false);
            }
        }
        Ok(true)
    }
}

fn read_msg<'a>(mut stream: &TcpStream, buf: &'a mut Vec<u8>) -> Result<CmdMsg<'a>, io::Error> {
    let mut msg_size = [0u8; 4];
    stream.read_exact(&mut msg_size)?;
    let msg_size = u32::from_be_bytes(msg_size);

    log!("msg_size={msg_size:?}");
    buf.resize(4 + msg_size as usize, 0);
    stream
        .set_read_timeout(Some(Duration::from_secs(5)))
        .expect("set read timeout");
    stream.read_exact(buf)?;
    stream.set_read_timeout(None).expect("remove read timeout");

    let msg = CmdMsg {
        cmd: u32::from_be_bytes(buf[..4].try_into().expect("infallible")),
        data: std::str::from_utf8(&buf[4..]).expect("utf-8"),
    };

    Ok(msg)
}

fn run() -> Result<(), MaybeErr> {
    let mut args = std::env::args();
    let program_name = args.next().expect("program name");

    let mut use_adb = false;
    let mut local_addr = String::from("127.0.0.1:7070");
    let mut adb_device_name = None;
    let mut mpv_path = String::from("mpv");

    while let Some(arg) = args.next() {
        match arg.as_str() {
            "--use-adb" => use_adb = true,
            "-s" => {
                let Some(arg) = args.next() else {
                    return MaybeErr::str("No device supplied after -s");
                };
                adb_device_name = Some(arg);
                use_adb = true;
            }
            "--mpv-path" => {
                let Some(arg) = args.next() else {
                    return MaybeErr::str("No mpv path supplied after");
                };
                mpv_path = arg;
            }
            addr if !addr.starts_with("-") => local_addr = arg,
            "--help" | "-h" | "-v" | "--version" => {
                println!(
                    "MediaIntentShare (by github.com/j-hc)
Usage:
  {program_name} [TARGET] [OPTIONS]

Arguments:
  TARGET                [default: 127.0.0.1:7070]

Options:
      --use-adb         Use adb reverse.                [default: no]
      --mpv-path        Path to mpv executable
  -s <SERIAL>           Pass the device serial to adb.

  -h, --help"
                );
                return Ok(());
            }
            cmd => {
                loge!("Unknown flag {cmd}");
                return MaybeErr::none();
            }
        }
    }

    match Command::new(&mpv_path).arg("--version").output() {
        Ok(o) => log!("{}", String::from_utf8_lossy_owned(o.stdout)),
        Err(e) => {
            loge!("mpv error ('{}'): {}", mpv_path, e);
            return MaybeErr::none();
        }
    }
    let adb_device_name = adb_device_name.as_deref();

    let listener = TcpListener::bind(&local_addr)?;

    if use_adb {
        let devices = adb_devices(adb_device_name)?;
        if devices == 0 {
            loge!("No adb device connected {}", adb_device_name.unwrap_or(""));
            return MaybeErr::none();
        } else if devices != 1 {
            loge!("Multiple adb devices are connected");
            return MaybeErr::none();
        }

        let port = local_addr.split(':').nth(1).expect("valid addr");
        adb_reverse(adb_device_name, port)?;
    }

    println!();
    log!("Listening on {local_addr}");

    let mpv_path = mpv_path.leak();
    let media_control = MediaControl::new()?;
    for stream in listener.incoming() {
        let stream = match stream {
            Ok(stream) => stream,
            Err(e) => {
                loge!("Error accept stream: {e:?}");
                continue;
            }
        };

        log!(
            "Connected {}",
            stream.peer_addr().expect("peer addr available")
        );
        let mut client = ClientState::new(stream, mpv_path);
        client.run_looper(&media_control);
    }
    Ok(())
}

fn main() -> ExitCode {
    match run() {
        Ok(()) => ExitCode::SUCCESS,
        Err(MaybeErr(e)) => {
            if let Some(e) = e {
                loge!("Error: {}", e)
            }
            ExitCode::FAILURE
        }
    }
}

fn mpv_command(intent: &IntentUri, volume: u32, mpv_path: &'static str) -> Command {
    let mut cmd = Command::new(mpv_path);
    cmd.arg(intent.data_uri);

    // start pos
    cmd.arg("--save-position-on-quit");
    if let Some(pos) = intent
        .extras
        .get("position")
        .or_else(|| intent.extras.get("startfrom"))
    {
        // position is passed as milliseconds
        let pos = if pos.len() >= 4 {
            &pos[..pos.len() - 3]
        } else {
            "0"
        };
        cmd.arg(format!("--start={pos}"));
    }
    cmd.arg("--hr-seek=absolute");

    // subtitle
    if let Some(sub) = intent.extras.get("forcedsrt") {
        cmd.arg(format!("--sub-file={sub}"));
    }

    // title
    if let Some(title) = intent
        .extras
        .get("forcename")
        .or_else(|| intent.extras.get("title"))
    {
        cmd.arg(format!("--force-media-title={title}"));
    }

    // headers
    if let Some(headers) = intent.extras.get("headers") {
        let arg = headers.split('&').collect::<Vec<&str>>().join(",");
        if !arg.is_empty() {
            cmd.arg(format!("--http-header-fields={arg}"));
        }
    }

    cmd.arg(format!("--volume={volume}"));

    cmd.arg("--demuxer-lavf-o-append=protocol_whitelist=file,http,https,tcp,tls");
    cmd.arg("--window-maximized");
    cmd.arg("--msg-level=all=error");

    cmd.stdin(Stdio::null());
    cmd
}

fn err_from_stderr(out: &Output) -> io::Result<()> {
    if !out.status.success() {
        let stderr = String::from_utf8_lossy(&out.stderr);
        Err(io::Error::other(stderr))
    } else {
        Ok(())
    }
}

fn adb_cmd(name: Option<&str>) -> Command {
    let mut cmd = Command::new("adb");
    if let Some(name) = name {
        cmd.arg("-s");
        cmd.arg(name);
    }
    cmd
}

fn adb_devices(name: Option<&str>) -> Result<u8, io::Error> {
    let out = Command::new("adb").arg("devices").output()?;
    err_from_stderr(&out)?;

    let out = String::from_utf8(out.stdout).expect("utf-8");
    log!("{}\n", out.trim());
    let devices_cnt = out
        .trim()
        .lines()
        .skip(1)
        .filter_map(|line| {
            let mut it = line.split_ascii_whitespace();
            let cnt_name = it.next()?;
            if let Some(name) = name
                && name != cnt_name
            {
                return None;
            }
            it.next().map(|l| l == "device")
        })
        .count();
    Ok(devices_cnt as u8)
}

fn adb_reverse(name: Option<&str>, port: &str) -> Result<(), io::Error> {
    let port_arg = format!("tcp:{port}");

    let out = adb_cmd(name).args(["reverse", "--list"]).output()?;
    err_from_stderr(&out)?;
    let out = String::from_utf8(out.stdout).expect("utf-8");
    if out
        .trim()
        .lines()
        .any(|line| line.split_ascii_whitespace().skip(1).all(|c| c == port_arg))
    {
        log!("adb reverse list:\n{}", out.trim());
        return Ok(());
    }

    let out = adb_cmd(name)
        .args(["reverse", &port_arg, &port_arg])
        .output()?;
    err_from_stderr(&out)?;

    let out = adb_cmd(name).args(["reverse", "--list"]).output()?;
    err_from_stderr(&out)?;

    log!(
        "adb reverse created:\n{}",
        String::from_utf8(out.stdout).expect("utf-8").trim()
    );

    Ok(())
}

use media_intent_share::{
    IntentUri, MaybeErr, MediaControl, MediaControlApi, comptime_unreachable, log, loge,
};
use std::{
    collections::HashMap,
    error::Error,
    io::{self, Read},
    net::{TcpListener, TcpStream},
    process::{Child, Command, ExitCode, Output, Stdio},
    time::Duration,
};
