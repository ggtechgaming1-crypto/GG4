"""Source wiring checks and host timing exercise. Requires Python 3 and g++ on Linux."""
from pathlib import Path
import subprocess
root = Path(__file__).resolve().parents[1] / 'app/src/main'
def src(name):
    return (root / 'java/com/ggtech/pgps4' / (name + '.kt')).read_text()
cfg, ui, game, runtime, boot = map(src, ['GameConfigManager','SettingsTabsUi','GamePlayScreen','RuntimeEngine','GameBootManager'])
assert 'ResolutionOption("540p", 960, 540)' in runtime
assert 'if (saveDisplay && k == "global")' in cfg
assert ui.count('saveDisplay = true') == 1
assert 'saveDisplay = true' not in ui.split('fun AudioSystemSettingsTab')[1]
for key, field in [('internal_screen_width','internalScreenWidth'),('internal_screen_height','internalScreenHeight'),('window_width','windowWidth'),('window_height','windowHeight')]:
    assert f'putInt("global_{field}"' in cfg
    assert f'getInt("global_{field}"' in cfg + runtime
    assert f'int("{field}"' not in cfg
    assert f'gpu.put("{key}", cfg.{field}' in cfg
assert game.index('holder.setFixedSize(output.windowWidth, output.windowHeight)') < game.index('holder.addCallback')
assert 'surfaceSize = "${width}x$height"' in game
assert 'val effectivePacerFps = if (thermalProfile == "compat") 0 else GameConfigManager.renderFpsTarget(ctx)' in boot
assert 'initialFpsLimit = effectivePacerFps' in boot
assert 'if (getThermalProfile(context) == "cool") 30 else 0' in cfg
assert 'if (getThermalProfile(context) in listOf("cool", "compat")) return "off"' in cfg
assert 'if (getThermalProfile(context) == "compat") return 60' in cfg
assert 'PGPS4_SKIP_PACER=' in boot
assert 'envp.contains("PGPS4_SKIP_PACER=1")' in src("BionicRuntimeService")
assert 'RenderFrameMonitor.nativeStart(renderTarget)' in src("BionicRuntimeService")
assert 'if (!renderReady) null else Thread' in src("BionicRuntimeService")
assert 'setFrameRate(' not in game
assert 'getRenderSample()' in game and 'GG4_RENDER_FPS=' in boot
assert 'last_fps_diagnostics.txt' in boot
assert 'runtimeExitCode = code' in boot and 'GameBootManager.runtimeExitCode' in src("MainActivity")
assert 'activeConn !== conn || !ended.compareAndSet(false, true)' in src("BionicRuntimeClient")
print('Display and Cool mode wiring checks passed')
# Exercise the guest-work timing and forwarding, not an Android display hint.
subprocess.run(["bash", str(root.parents[2] / "scripts/check_render_bridge.sh")], check=True)

assert 'readbacksMode = 2, copyGPUBuffers = true' in cfg
assert 'cfg.readbacksMode.coerceIn(0, 2).toString()' in cfg
assert 'cfg.readbackLinearImages.toString()' in cfg
assert 'if (useTitleCompat(context, titleId)) return 60' in cfg
assert 'if (useTitleCompat(context, titleId)) return "off"' in cfg
assert 'GameBootManager.titleKey(playingBin)' in src('MainActivity')
assert 'GameConfigManager.setTitleCompat(screenCtx, titleId, enabled)' in game
assert 'cleanBrokenStubTomls' not in cfg and 'cfg.delete()' not in runtime
assert 'android.util.AtomicFile(file)' in cfg
assert 'writer !== target' in src('BachataControlServer')
assert 'val version = GameBootManager.getGpuLogVersion()' in game
assert 'lastWaitMs' in boot and 'regmem_stall' in boot
print('Profile, configuration, controller and diagnostic source checks passed')
assert 'name == "captainblood"' in cfg
assert 'copyGPUBuffers = cb == "A"' in cfg and 'if (cb in listOf("A", "B", "C", "D"))' in cfg
assert 'probe?.record(line)' in boot and 'Copy test report' in game
assert 'GameConfigManager.identifyGame(bin)' in src('MainActivity')
print("Captain profile and report wiring passed")

# Cool All must converge to one effective profile despite old title settings.
cool = cfg.split("fun applyCoolAll(context: Context): GameConfig", 1)[1].split("fun setRenderFpsTarget", 1)[0]
for check in (
    '.putString("thermal_profile", "cool")',
    '.putString("global_resLabel", "540p")',
    '.putInt("global_internalScreenWidth", 960)',
    '.putInt("global_internalScreenHeight", 540)',
    '.putInt("global_windowWidth", 960)',
    '.putInt("global_windowHeight", 540)',
    '.putBoolean("enable_main_system_log", false)',
    '.putBoolean("enable_gpu_driver_log", false)',
    '.putBoolean("record_render_fps_diagnostics", false)',
    '.putBoolean("global_dumpShaders", false)',
    'GameBootManager.setMainSystemLogEnabled(false)',
    'GameBootManager.setGpuDriverLogEnabled(false)',
):
    assert check in cool, check
assert 'if (getThermalProfile(context) == "cool") 30 else' in cfg.split('fun renderFpsTarget', 1)[1].split('fun applyCoolAll', 1)[0]
assert 'getThermalProfile(context) != "cool" && (' in cfg
assert 'getThermalProfile(context) != "cool" && titleId != "global"' in cfg
assert 'cfg = GameConfigManager.applyCoolAll(context)' in ui
assert 'remember(thermalProfile) { mutableStateOf(GameConfigManager.renderFpsTarget(context)) }' in ui
assert 'Cool mode cannot verify render pacing; launch stopped' in src('BionicRuntimeService')
assert 'BACHATA_HOTPATH_LOGGING=${if (wantAnyLog) "1" else "0"}' in boot
print("Cool All one-tap profile, logs off, verified-pacer requirement passed")
