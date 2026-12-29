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

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;

import fr.paris.lutece.plugins.scheduler.quartz.Constants;
import fr.paris.lutece.portal.service.daemon.Daemon;
import fr.paris.lutece.portal.service.daemon.DaemonRunner;
import fr.paris.lutece.portal.service.plugin.PluginService;

/**
 * Job Class that delegates the job execution to a Lutece Daemon 
 */
@DisallowConcurrentExecution
public class DaemonJob implements Job
{

    /** lutece-core 8.1 runs the daemon and logs what the run did (DaemonRunner); lutece-core 8.0 does not have this class */
    private static final boolean RUN_BY_CORE = isRunByCore( );

    /** lutece-core 8.1.1 gives the text to show for a failed run */
    private static final boolean FAILURE_LOGS_BY_CORE = RUN_BY_CORE && hasFailureLogs( );

    private final Daemon _daemon;

    /**
     * Create a new DelegatingJob.
     * 
     * @param daemon
     *            the Runnable implementation to delegate to
     */
    public DaemonJob( Daemon daemon )
    {
        this._daemon = daemon;
    }

    /**
     * Delegates execution to the underlying Runnable.
     */
    @Override
    public void execute( JobExecutionContext context ) throws JobExecutionException
    {
        try
        {
            if ( PluginService.isPluginEnable( _daemon.getPluginName( ) ) )
            {
                if ( RUN_BY_CORE )
                {
                    DaemonRunner.run( context.getJobDetail( ).getJobDataMap( ).getString( Constants.DAEMON_ENTRY_ID_JOB_MAP_KEY ), _daemon );
                }
                else
                {
                    _daemon.run( );
                }

                context.setResult( _daemon.getLastRunLogs( ) );
            }
            else
            {
                context.setResult( "Plugin not enabled" );
            }
        }
        catch( Exception e )
        {
            if ( FAILURE_LOGS_BY_CORE )
            {
                // the result is kept as the logs of the run: without it, the screen shows the logs of the last successful one
                context.setResult( DaemonRunner.getFailureLogs( context.getJobDetail( ).getJobDataMap( ).getString( Constants.DAEMON_ENTRY_ID_JOB_MAP_KEY ), e ) );
            }
            throw new JobExecutionException( "Error retrieving or executing Daemon instance", e );
        }
    }

    private static boolean isRunByCore( )
    {
        try
        {
            Class.forName( "fr.paris.lutece.portal.service.daemon.DaemonRunner", false, DaemonJob.class.getClassLoader( ) );
            return true;
        }
        catch( ClassNotFoundException e )
        {
            return false;
        }
    }

    private static boolean hasFailureLogs( )
    {
        try
        {
            DaemonRunner.class.getMethod( "getFailureLogs", String.class, Throwable.class );
            return true;
        }
        catch( NoSuchMethodException e )
        {
            return false;
        }
    }
}
