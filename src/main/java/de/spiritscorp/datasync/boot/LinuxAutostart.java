package de.spiritscorp.datasync.boot;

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

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import de.spiritscorp.datasync.io.Debug;

/**
 * Manages per-user Linux/Unix XDG autostart {@code .desktop} entries and extracted application icons
 * for DataSync. Delegates shared JVM arguments, JAR resolution, and boot flags to {@link AutostartManager}.
 *
 * @author Tom Spirit
 */
final class LinuxAutostart {

	/** Parent manager providing shared JVM arguments, JAR resolution, and boot flag resolution. */
	private final AutostartManager manager;

	/** Relative path of the XDG autostart desktop entry beneath the config directory. */
	static final String ENTRY_PATH = "autostart/de.spiritscorp.datasync.desktop";

	/** Relative path of the extracted icon beneath the XDG data directory. */
	static final String ICON_DST = "icons/de.spiritscorp.datasync.png";

	/** Classpath resource path of the application icon (adjust to actual path under resources). */
	static final String ICON_SRC = "/icons/64x64.png";

	/** Fallback system icon theme name when the application icon cannot be extracted. */
	static final String DEFAULT_ICON = "system-run";

	/** Freedesktop desktop entry template for Linux autostart including the KDE panel delay extension. */
	static final String ENTRY_TEMPLATE = """
			[Desktop Entry]
			Type=Application
			Name=DataSync
			Exec=%s
			Icon=%s
			Terminal=false
			StartupNotify=false
			X-KDE-autostart-after=panel
			""";

	/** Pattern matching characters rejected in Linux executable and JAR paths. */
	private static final Pattern INVALID_CHARS = Pattern.compile( "[%$\"`\\\\\\p{Cntrl}]" );

	/**
	 * Creates a new {@code LinuxAutostart} handler backed by the given {@link AutostartManager}.
	 *
	 * @param manager parent manager supplying shared autostart configuration
	 */
	LinuxAutostart( final AutostartManager manager ) { this.manager = manager; }

	/**
	 * Writes or deletes the XDG autostart {@code .desktop} entry and extracted application icon. Resolves base directories from {@code XDG_CONFIG_HOME}
	 * and {@code XDG_DATA_HOME} when set to absolute paths, falling back to {@code user.home/.config} and {@code user.home/.local/share}.
	 *
	 * @param set {@code true} to create or overwrite the entry, {@code false} to remove it
	 * @return {@code false} if path resolution, validation, or file access fails
	 */
	boolean configureLinuxAutostart( final boolean set ) {
		final Path configDir = resolveXdgDirectory( "XDG_CONFIG_HOME", ".config" );
		final Path dataDir = resolveXdgDirectory( "XDG_DATA_HOME", ".local", "share" );
		final Path entry = configDir.resolve( ENTRY_PATH );
		final Path iconFile = dataDir.resolve( ICON_DST );
		try {
			if( set ) {
				final String execLine = desktopCommand();
				final String iconValue = extractDesktopIcon( iconFile );
				Files.createDirectories( entry.getParent() );
				Files.writeString( entry, ENTRY_TEMPLATE.formatted( execLine, iconValue ) );
				Debug.printDebug( "[LinuxAutostart] Wrote Linux autostart entry: %s", entry );
			}else {
				Debug.printDebug( "[LinuxAutostart] Removing Linux autostart entry: %s", entry );
				Files.deleteIfExists( entry );
				Files.deleteIfExists( iconFile );
			}
		}catch( final IOException | IllegalStateException | URISyntaxException e ) {
			Debug.printError( "[LinuxAutostart Error] Updating desktop autostart entry failed: %s", e.getMessage() );
			Debug.printException( getClass(), e );
			return false;
		}
		return true;
	}

	/**
	 * Resolves an XDG base directory from the given environment variable or falls back to {@code user.home}.
	 * Blank or relative environment values are ignored as required by the XDG Base Directory specification.
	 *
	 * @param envName       name of the XDG environment variable
	 * @param fallbackParts relative directory segments beneath {@code user.home}
	 * @return resolved base directory path
	 */
	private Path resolveXdgDirectory( final String envName, final String... fallbackParts ) {
		final String envValue = System.getenv( envName );
		if( envValue != null && !envValue.isBlank() && Path.of( envValue ).isAbsolute() ) return Path.of( envValue );
		return Path.of( System.getProperty( "user.home" ), fallbackParts );
	}

	/**
	 * Extracts the bundled application icon to {@code iconFile} so desktop environments can load it
	 * outside the JVM. Falls back to {@link #DEFAULT_ICON} if the resource is missing or copying fails.
	 *
	 * @param iconFile destination path inside the XDG data icons directory
	 * @return absolute normalized icon path or {@link #DEFAULT_ICON} on fallback
	 */
	private String extractDesktopIcon( final Path iconFile ) {
		try( InputStream iStream = AutostartManager.class.getResourceAsStream( ICON_SRC ) ) {
			if( iStream == null ) {
				Debug.printDebug( "[LinuxAutostart] Icon resource '%s' not found, falling back to '%s'", ICON_SRC, DEFAULT_ICON );
				return DEFAULT_ICON;
			}
			Files.createDirectories( iconFile.getParent() );
			Files.copy( iStream, iconFile, StandardCopyOption.REPLACE_EXISTING );
			Debug.printDebug( "[LinuxAutostart] Extracted desktop icon to: %s", iconFile );
			return iconFile.toAbsolutePath().normalize().toString();
		}catch( final IOException e ) {
			Debug.printError( "[LinuxAutostart Error] Extracting desktop icon failed: %s", e.getMessage() );
			Debug.printException( getClass(), e );
			return DEFAULT_ICON;
		}
	}

	/**
	 * Builds the escaped {@code Exec=} command line for Linux autostart. Validates that either {@code jpackage.app-path} or the resolved {@code java} binary
	 * and JAR archive are valid absolute, readable regular files before appending {@link #computeBootFlags()}.
	 * Splits {@link #JAVA_ARGS} into separate tokens so JVM flags are not quoted into one argument.
	 *
	 * @return space-joined, desktop-entry-escaped command line
	 * @throws URISyntaxException if the {@code CodeSource} URI cannot be converted to a path
	 */
	private String desktopCommand() throws URISyntaxException {
		final List<String> cmd = new ArrayList<>();
		final String appPath = System.getProperty( AutostartManager.JPKG_PATH_PROP );
		if( appPath != null && !appPath.isBlank() ) {
			final Path exePath = validateLinuxPath( appPath, "Application executable" );
			Debug.printDebug( "[LinuxAutostart] Using jpackage executable: %s", exePath );
			cmd.add( exePath.toString() );
		}else {
			final String javaBin = ProcessHandle.current().info().command().orElseGet(
					() -> Path.of( System.getProperty( "java.home" ), "bin", "java" ).toString()
			);
			if( javaBin == null || javaBin.isBlank() )
				throw new IllegalStateException( "Java binary path must point to 'java': " + javaBin );
			final Path javaPath = validateLinuxPath( javaBin, "Java binary" );
			if( javaPath.getFileName() == null || !"java".equals( javaPath.getFileName().toString() ) )
				throw new IllegalStateException( "Java binary path must point to 'java': " + javaBin );
			final Path jarPath = validateLinuxPath( manager.resolveJarPath().toString(), "Application JAR" );
			Debug.printDebug( "[LinuxAutostart] Using JAR launch mode: %s", jarPath );
			cmd.add( javaPath.toString() );
			cmd.addAll( List.of( AutostartManager.JAVA_ARGS.split( " " ) ) );
			cmd.add( jarPath.toString() );
		}
		cmd.addAll( manager.computeBootFlags() );
		return cmd.stream().map( this::escapeDesktopArg ).collect( Collectors.joining( " " ) );
	}

	/**
	 * Validates that {@code rawPath} is non-blank, contains no forbidden characters, is absolute, and points to an existing readable regular file.
	 *
	 * @param rawPath raw path string to validate
	 * @param label   descriptive label used in error messages
	 * @return validated {@link Path} instance
	 */
	private Path validateLinuxPath( final String rawPath, final String label ) {
		if( INVALID_CHARS.matcher( rawPath ).find() )
			throw new IllegalStateException( "Invalid " + label + " path: " + rawPath );
		final Path path = Path.of( rawPath );
		if( !path.isAbsolute() )
			throw new IllegalStateException( label + " path must be absolute: " + rawPath );
		if( !Files.isRegularFile( path ) || !Files.isReadable( path ) )
			throw new IllegalStateException( label + " not found or not readable: " + rawPath );
		return path;
	}

	/**
	 * Escapes a single argument for the Freedesktop {@code Exec=} key. Simple tokens (including {@code =}) pass through unquoted;
	 * all others escape {@code \}, {@code "}, and {@code `}, then double backslashes to survive the initial {@code .desktop} general string parser pass.
	 *
	 * @param value raw command argument or file path
	 * @return safe token suitable for {@code Exec=}
	 */
	private String escapeDesktopArg( final String value ) {
		if( value.matches( "[a-zA-Z0-9_./=-]+" ) ) return value;
		// Escape Exec reserved chars first, then double backslashes for the .desktop string parser
		final String escaped = value.replace( "\\", "\\\\" ).replace( "\"", "\\\"" ).replace( "`", "\\`" );
		return "\"" + escaped.replace( "\\", "\\\\" ) + "\"";
	}
}
