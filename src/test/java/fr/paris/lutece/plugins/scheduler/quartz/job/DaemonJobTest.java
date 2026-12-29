/*
 * Copyright (c) 2002-2025, City of Paris
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions
 * are met:
 *
 *  1. Redistributions of source code must retain the above copyright notice
 *     and the following disclaimer.
 *
 *  2. Redistributions in binary form must reproduce the above copyright notice
 *     and the following disclaimer in the documentation and/or other materials
 *     provided with the distribution.
 *
 *  3. Neither the name of 'Mairie de Paris' nor 'Lutece' nor the names of its
 *     contributors may be used to endorse or promote products derived from
 *     this software without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
 * AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
 * IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
 * ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDERS OR CONTRIBUTORS BE
 * LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
 * CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF
 * SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS
 * INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN
 * CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 * ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE
 * POSSIBILITY OF SUCH DAMAGE.
 *
 * License 1.0
 */
package fr.paris.lutece.plugins.scheduler.quartz.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.quartz.JobDetail;
import org.quartz.JobBuilder;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;

import fr.paris.lutece.plugins.scheduler.quartz.Constants;
import fr.paris.lutece.portal.service.daemon.Daemon;

/**
 * A daemon run by Quartz is logged as with the scheduler of the core: one line for a run that did something, one error for a failed run
 */
class DaemonJobTest
{
    private static final String ID = "junitQuartzDaemon";
    private final List<LogEvent> _listEvents = new CopyOnWriteArrayList<>( );
    private AbstractAppender _appender;
    private Object _result;

    @BeforeEach
    void startCapture( )
    {
        _appender = new AbstractAppender( "daemonJobTest", null, null, true, Property.EMPTY_ARRAY )
        {
            @Override
            public void append( LogEvent event )
            {
                _listEvents.add( event.toImmutable( ) );
            }
        };
        _appender.start( );
        root( ).addAppender( _appender, Level.ALL, null );
        LoggerContext.getContext( false ).updateLoggers( );
    }

    @AfterEach
    void stopCapture( )
    {
        root( ).removeAppender( "daemonJobTest" );
        _appender.stop( );
    }

    @Test
    void testRunIsSummedUp( ) throws JobExecutionException
    {
        new DaemonJob( new TestDaemon( null ) ).execute( context( ) );

        assertEquals( "done", _result );
        assertEquals( 1, _listEvents.stream( ).filter( e -> e.getLevel( ) == Level.INFO && ( "lutece.daemon." + ID ).equals( e.getLoggerName( ) )
                && e.getMessage( ).getFormattedMessage( ).startsWith( "Daemon " + ID + " : 2 item(s) handled, " ) ).count( ) );
    }

    @Test
    void testFailureIsLoggedAndGivenToQuartz( )
    {
        RuntimeException failure = new IllegalStateException( "junit" );
        JobExecutionException e = assertThrows( JobExecutionException.class, ( ) -> new DaemonJob( new TestDaemon( failure ) ).execute( context( ) ) );

        assertSame( failure, e.getCause( ) );
        // the screen of the daemons shows the failure, not the logs of the last successful run
        String strLogs = (String) _result;
        assertTrue( strLogs.contains( "IllegalStateException" ) && strLogs.contains( ID ), strLogs );
        assertFalse( strLogs.contains( "junit)" ), strLogs );
        assertEquals( 1, _listEvents.stream( ).filter( ev -> ev.getLevel( ) == Level.ERROR && ev.getThrown( ) == failure ).count( ) );
    }

    private static LoggerConfig root( )
    {
        LogManager.getLogger( DaemonJobTest.class );
        return LoggerContext.getContext( false ).getConfiguration( ).getRootLogger( );
    }

    private JobExecutionContext context( )
    {
        JobDetail detail = JobBuilder.newJob( DaemonJob.class ).withIdentity( ID ).usingJobData( Constants.DAEMON_ENTRY_ID_JOB_MAP_KEY, ID ).build( );
        return (JobExecutionContext) Proxy.newProxyInstance( DaemonJobTest.class.getClassLoader( ), new Class [ ] { JobExecutionContext.class },
                ( proxy, method, args ) -> {
                    if ( "getJobDetail".equals( method.getName( ) ) )
                    {
                        return detail;
                    }
                    if ( "setResult".equals( method.getName( ) ) )
                    {
                        _result = args [0];
                    }
                    return null;
                } );
    }

    private static final class TestDaemon extends Daemon
    {
        private final RuntimeException _failure;

        TestDaemon( RuntimeException failure )
        {
            _failure = failure;
            setPluginName( "core" );
        }

        @Override
        public void run( )
        {
            if ( _failure != null )
            {
                throw _failure;
            }
            countHandled( "item(s) handled", 2 );
            setLastRunLogs( "done" );
        }
    }
}
