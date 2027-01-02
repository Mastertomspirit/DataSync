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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

import java.io.InputStream;
import java.nio.file.CopyOption;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import de.spiritscorp.datasync.io.Debug;

/**
 * Unit tests verifying behavior of {@link AutostartManager} on unsupported operating systems.
 *
 * @author Tom Spirit
 */
@SuppressWarnings( "PMD.ControlFlowInTest" )
class AutostartManagerTest {

	/** System property identifying the active operating system name. */
	private static final String OS_PROP = "os.name";
	/** Saved {@code os.name} property restored after each test. */
	private String originalOsName;
	/** Static mock for {@link Debug} suppressing output and verifying error logging. */
	private MockedStatic<Debug> debugMock;

	/**
	 * Saves {@code os.name} and activates the static {@link Debug} mock.
	 */
	@BeforeEach
	void setUp() {
		originalOsName = System.getProperty( OS_PROP );
		debugMock = mockStatic( Debug.class );
	}

	/**
	 * Closes the {@link Debug} mock and restores the original {@code os.name} property.
	 */
	@AfterEach
	void tearDown() {
		debugMock.close();
		if( originalOsName == null )
			System.clearProperty( OS_PROP );
		else
			System.setProperty( OS_PROP, originalOsName );
	}

	/**
	 * Exercises {@code setAutostart(true)} with {@code null} and unsupported {@code os.name} values.
	 * Verifies that {@code false} is returned, no filesystem write or process execution occurs,
	 * and the unsupported OS error is logged via {@link Debug}.
	 *
	 * @param osName missing or unsupported operating system name
	 */
	@ParameterizedTest( name = "[{index}] Enable rejected for OS: {arguments}" )
	@NullSource
	@ValueSource( strings = { "Mac OS X", "Solaris" } )
	@DisplayName( "1. Should reject enable on unsupported OS" )
	void setAutostartUnsupportedOsEnableTest( final String osName ) {
		if( osName == null )
			System.clearProperty( OS_PROP );
		else
			System.setProperty( OS_PROP, osName );

		try( MockedStatic<Files> filesMock = mockStatic( Files.class, CALLS_REAL_METHODS );
				MockedConstruction<ProcessBuilder> pbMock = mockConstruction( ProcessBuilder.class ) ) {
			final boolean result = new AutostartManager().modAutostart( true );

			assertAll(
					"Unsupported OS enable handling for: " + osName,
					() -> assertFalse( result, "setAutostart(true) must return false on unsupported OS: " + osName ),
					() -> assertTrue( pbMock.constructed().isEmpty(), "No external process must be started on unsupported OS" ),
					() -> filesMock.verify( () -> Files.createDirectories( any( Path.class ), any( FileAttribute[].class ) ), never().description( "No directory must be created on unsupported OS" ) ),
					() -> filesMock.verify(
							() -> Files.writeString( any( Path.class ), anyString(), any( OpenOption[].class ) ),
							never().description( "No desktop entry must be written on unsupported OS" )
					),
					() -> filesMock.verify(
							() -> Files.copy( any( InputStream.class ), any( Path.class ), any( CopyOption[].class ) ),
							never().description( "No icon must be copied on unsupported OS" )
					),
					() -> debugMock.verify( () -> Debug.printError( anyString(), eq( osName ) ), times( 1 ).description( "Unsupported OS error must be logged for: " + osName ) )
			);
		}
	}

	/**
	 * Exercises {@code setAutostart(false)} with {@code null} and unsupported {@code os.name} values.
	 * Verifies that {@code false} is returned, no file deletion or process execution occurs,
	 * and the unsupported OS error is logged via {@link Debug}.
	 *
	 * @param osName missing or unsupported operating system name
	 */
	@ParameterizedTest( name = "[{index}] Disable rejected for OS: {arguments}" )
	@NullSource
	@ValueSource( strings = { "Mac OS X", "Solaris" } )
	@DisplayName( "2. Should reject disable on unsupported OS" )
	void setAutostartUnsupportedOsDisableTest( final String osName ) {
		if( osName == null )
			System.clearProperty( OS_PROP );
		else
			System.setProperty( OS_PROP, osName );

		try( MockedStatic<Files> filesMock = mockStatic( Files.class, CALLS_REAL_METHODS );
				MockedConstruction<ProcessBuilder> pbMock = mockConstruction( ProcessBuilder.class ) ) {
			final boolean result = new AutostartManager().modAutostart( false );

			assertAll(
					"Unsupported OS disable handling for: " + osName,
					() -> assertFalse( result, "setAutostart(false) must return false on unsupported OS: " + osName ),
					() -> assertTrue( pbMock.constructed().isEmpty(), "No external process must be started on unsupported OS" ),
					() -> filesMock.verify( () -> Files.deleteIfExists( any( Path.class ) ), never().description( "No file must be deleted on unsupported OS" ) ),
					() -> debugMock.verify( () -> Debug.printError( anyString(), eq( osName ) ), times( 1 ).description( "Unsupported OS error must be logged for: " + osName ) )
			);
		}
	}
}
