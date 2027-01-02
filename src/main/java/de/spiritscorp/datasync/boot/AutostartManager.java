package de.spiritscorp.datasync.boot;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.security.CodeSource;

/*-
 * 		Data Sync
 *
 * 		Copyright ©   2022    The Spirit
 * 		@email                        thespirit@spiritscorp.network
 *
 * 		This program is free software; you can redistribute it and/or modify
 * 		it under the terms of the GNU General Public License as published by
 * 		the Free Software Foundation; either version 3 of the License, or
 * 		(at your option) any later version.
 *
 * 		This program is distributed in the hope that it will be useful,
 * 		but WITHOUT ANY WARRANTY; without even the implied warranty of
 * 		MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * 		See the GNU General Public License for more details.
 *
 * 		You should have received a copy of the GNU General Public License
 * 		along with this program. If not, see <http://www.gnu.org/licenses/>.
 */

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import de.spiritscorp.datasync.CLIFlags;
import de.spiritscorp.datasync.Main;
import de.spiritscorp.datasync.io.Debug;
import de.spiritscorp.datasync.io.PreferenceManager;

/**
 * Manages per-user OS autostart entries for DataSync on Windows and Linux.
 * <p>
 * On Windows, a registry entry is written or removed under the current user's Run key. On Linux/Unix, a Freedesktop-compatible {@code .desktop}
 * file is written or removed under {@code $XDG_CONFIG_HOME/autostart} (falling back to {@code ~/.config/autostart}), and the
 * application icon is extracted to {@code $XDG_DATA_HOME/icons} (falling back to {@code ~/.local/share/icons}) when available on the classpath.
 * </p>
 *
 * @author Tom Spirit
 */
public class AutostartManager {

	/** System property set by {@code jpackage} launchers pointing to the native executable. */
	static final String JPKG_PATH_PROP = "jpackage.app-path";

	/** Fixed JVM arguments used when launching DataSync as a JAR on autostart. */
	static final String JAVA_ARGS = "--enable-native-access=javafx.graphics "
			+ "-Dapp.instance.name=DataSync_v" + Main.VERSION
			+ " -Xms32m -Xmx4096m -jar";

	/**
	 * Configures DataSync to launch when the user signs in on Windows or Linux. Dispatches to the platform-specific handler based on {@code os.name};
	 * unsupported operating systems log an error and return {@code false}.
	 *
	 * @param set whether to register or remove the autostart entry
	 * @return {@code true} on success, {@code false} if unsupported or updating the entry failed
	 */
	public boolean modAutostart( final boolean set ) {
		final String possibleOS = System.getProperty( "os.name" );
		String operatingSystem = "";
		if( possibleOS != null ) operatingSystem = possibleOS.toLowerCase( Locale.getDefault() );
		if( operatingSystem.contains( "win" ) )
			return new WindowsAutostart( this ).configureWindowsAutostart( set );
		else if( operatingSystem.contains( "nix" ) || operatingSystem.contains( "aix" ) || operatingSystem.contains( "nux" ) )
			return new LinuxAutostart( this ).configureLinuxAutostart( set );
		Debug.printError( "[AutostartManager Error] Unsupported operating system for autostart: %s", possibleOS );
		return false;
	}

	/**
	 * Collects the CLI flags for autostart launches. {@link CLIFlags#BOOT_DELAY} is always included; {@link CLIFlags#DEBUG_TO_FILE} and
	 * {@link CLIFlags#CONFIG_DIR} are added only when active in the current session.
	 *
	 * @return ordered list of CLI flags and flag arguments
	 */
	List<String> computeBootFlags() {
		final List<String> flags = new ArrayList<>();
		final PreferenceManager manager = PreferenceManager.getInstance();
		flags.add( CLIFlags.BOOT_DELAY.getLongFlag() );
		if( Main.isDebugToFile() ) flags.add( CLIFlags.DEBUG_TO_FILE.getLongFlag() );
		if( manager.isCustomConfigDir() ) {
			flags.add( CLIFlags.CONFIG_DIR.getLongFlag() );
			flags.add( manager.getConfigPath().getParent().toString() );
		}
		return flags;
	}

	/**
	 * Resolves the absolute, normalized path of the JAR archive containing {@link Main}.
	 * Using {@link CodeSource} avoids picking up CLI arguments passed during the current session.
	 *
	 * @return absolute normalized path of {@link Main}'s code source location
	 * @throws URISyntaxException if the code source URL is not a valid URI
	 */
	Path resolveJarPath() throws URISyntaxException {
		final CodeSource source = Main.class.getProtectionDomain().getCodeSource();
		if( source == null || source.getLocation() == null ) throw new IllegalStateException( "Unable to determine application JAR location" );
		return Path.of( source.getLocation().toURI() ).toAbsolutePath().normalize();
	}
}
