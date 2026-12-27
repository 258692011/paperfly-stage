package cn.paperfly.workbench.update;

import static cn.paperfly.workbench.update.UpdateSource.*;
import static org.junit.Assert.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class UpdateSourceTest {
    private UpdateRelease release(UpdateSource source, String version) {
        return UpdateRelease.fromPublic(source,version,"notes",source.downloadUrl(version),123,"a".repeat(64));
    }

    @Test public void autoUsesNewestStableAndPrefersGiteeForIdenticalFiles() throws Exception {
        UpdateRelease ge=release(GITEE,"2.0.9"), gh=release(GITHUB,"2.0.10");
        assertSame(gh,AUTO.check(s->s==GITEE?ge:gh,()->false).release);
        assertSame(gh,AUTO.check(s->s==GITEE?null:gh,()->false).release);
        assertSame(ge,AUTO.check(s->s==GITEE?ge:null,()->false).release);
        assertSame(ge,AUTO.check(s->s==GITEE?ge:release(GITHUB,"2.0.8"),()->false).release);
        assertSame(ge,AUTO.check(s->s==GITEE?ge:release(GITHUB,"2.0.9"),()->false).release);
        assertNull(AUTO.check(s->null,()->false).release);
    }

    @Test public void autoDetectsConflictingFiles() {
        UpdateRelease ge=release(GITEE,"2.0.9");
        for(UpdateRelease mismatch:new UpdateRelease[]{
                UpdateRelease.fromPublic(GITHUB,ge.version,"",GITHUB.downloadUrl(ge.version),124,ge.sha256),
                UpdateRelease.fromPublic(GITHUB,ge.version,"",GITHUB.downloadUrl(ge.version),123,"0".repeat(64))}){
            assertThrows(IllegalArgumentException.class,()->AUTO.check(s->s==GITEE?ge:mismatch,()->false));
        }
    }

    @Test public void unavailableOrMalformedSourceDoesNotHideHealthyResult() throws Exception {
        for(UpdateSource good:new UpdateSource[]{GITEE,GITHUB}){
            UpdateSource.Result result=AUTO.check(s->{
                if(s!=good)throw new IllegalArgumentException();
                return release(s,"2.0.3");
            },()->false);
            assertEquals(good,result.checked);
            assertEquals(good,result.release.source);
            UpdateSource.Result latest=AUTO.check(s->{if(s!=good)throw new IOException();return null;},()->false);
            assertEquals(good,latest.checked);
            assertNull(latest.release);
        }
        assertThrows(IOException.class,()->AUTO.check(s->{throw new IOException();},()->false));
    }

    @Test public void explicitChoiceAndNasNeverProbeOtherHosts() throws Exception {
        for(UpdateSource source:new UpdateSource[]{GITEE,GITHUB,NAS}){
            List<UpdateSource> calls=new ArrayList<>();
            assertThrows(IOException.class,()->source.check(s->{calls.add(s);throw new IOException();},()->false));
            assertEquals(List.of(source),calls);
        }
        assertThrows(IllegalArgumentException.class,()->NAS.download(release(GITHUB,"2.0.3"),s->fail(),()->false));
    }

    @Test public void onlyAutomaticDownloadsRetryOnceInEitherDirection() throws Exception {
        for(UpdateSource first:new UpdateSource[]{GITEE,GITHUB}){
            List<UpdateSource> calls=new ArrayList<>();
            UpdateRelease release=release(first,"2.0.3");
            UpdateSource.Transfer fail=s->{calls.add(s);throw new IOException();};
            assertThrows(IOException.class,()->AUTO.download(release,fail,()->false));
            assertEquals(List.of(first,first==GITEE?GITHUB:GITEE),calls);
            calls.clear();
            assertThrows(IOException.class,()->first.download(release,fail,()->false));
            assertEquals(List.of(first),calls);
            calls.clear();
            AUTO.download(release,calls::add,()->false);
            assertEquals(List.of(first),calls);
        }
    }

    @Test public void cancellationStopsFallback() {
        List<UpdateSource> calls=new ArrayList<>();
        assertThrows(IOException.class,()->AUTO.check(s->{calls.add(s);throw new IOException();},()->true));
        assertEquals(List.of(GITEE),calls);
        calls.clear();
        assertThrows(IOException.class,()->AUTO.download(release(GITHUB,"2.0.3"),s->{
            calls.add(s);throw new IOException();
        },()->true));
        assertEquals(List.of(GITHUB),calls);
    }
}
