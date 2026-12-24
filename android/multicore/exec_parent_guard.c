/*
 * Minimal launcher: the proxy child cannot outlive the Android service process.
 * No sockets, profile access, credential handling, or privilege escalation here.
 */
#include <sys/prctl.h>
#include <sys/types.h>
#include <signal.h>
#include <unistd.h>
int main(int argc,char **argv){
    if(argc<2||!argv[1]||argv[1][0]!='/')return 64;
    pid_t parent=getppid();
    if(parent<=1)return 65;
    if(prctl(PR_SET_PDEATHSIG,SIGKILL,0,0,0)!=0)return 66;
    if(getppid()!=parent)return 67;
    execv(argv[1],argv+1);
    return 68;
}
