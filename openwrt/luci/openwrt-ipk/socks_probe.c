/* Test-only, synthetic SOCKS5 loopback witness. No credentials. */
#include <sys/socket.h>
#include <sys/time.h>
#include <arpa/inet.h>
#include <unistd.h>
#include <stdio.h>
#include <string.h>
#include <stdlib.h>
#include <signal.h>
static void fail(const char *s){fprintf(stderr,"%s\n",s);exit(1);}
static void sendall(int fd,const void *buf,size_t n){const unsigned char *p=buf;while(n){ssize_t a=send(fd,p,n,0);if(a<=0)fail("SEND_FAIL");p+=a;n-=a;}}
static void readall(int fd,void *buf,size_t n){unsigned char *p=buf;while(n){ssize_t a=recv(fd,p,n,0);if(a<=0)fail("RECV_FAIL");p+=a;n-=a;}}
int main(void){
 alarm(25);
 int fd=socket(AF_INET,SOCK_STREAM,0);if(fd<0)fail("SOCKET_FAIL");
 struct timeval tv={12,0};
 setsockopt(fd,SOL_SOCKET,SO_RCVTIMEO,&tv,sizeof(tv));setsockopt(fd,SOL_SOCKET,SO_SNDTIMEO,&tv,sizeof(tv));
 struct sockaddr_in a={.sin_family=AF_INET,.sin_port=htons(1089)};inet_pton(AF_INET,"127.0.0.1",&a.sin_addr);
 if(connect(fd,(struct sockaddr*)&a,sizeof(a)))fail("LOOPBACK_CONNECT_FAIL");
 unsigned char cmd[]={5,1,0},reply[512];sendall(fd,cmd,sizeof(cmd));readall(fd,reply,2);
 if(reply[0]!=5||reply[1]!=0)fail("SOCKS_GREETING_FAIL");puts("SOCKS5_GREETING_PASS");
 unsigned char req[]={5,1,0,1,198,18,0,1,0x46,0xa0};sendall(fd,req,sizeof(req));readall(fd,reply,4);
 if(reply[0]!=5||reply[1]!=0){fprintf(stderr,"SOCKS_CONNECT_FAIL code=%u\n",reply[1]);return 1;}
 size_t rem;if(reply[3]==1)rem=6;else if(reply[3]==4)rem=18;else if(reply[3]==3){readall(fd,reply,1);rem=reply[0]+2;}else fail("SOCKS_ADDR_FAIL");
 readall(fd,reply,rem);puts("SOCKS5_CONNECT_PASS");
 const char *q="GET / HTTP/1.1\r\nHost: fixture\r\nConnection: close\r\n\r\n";sendall(fd,q,strlen(q));
 char data[8192];size_t n=0;while(n<sizeof(data)-1){ssize_t k=recv(fd,data+n,sizeof(data)-1-n,0);if(k<=0)break;n+=k;data[n]=0;if(strstr(data,"MBF-TSUBASA-IPK-SYNTHETIC-PASS")){puts("SOCKS5_SYNTHETIC_HTTP_PASS");close(fd);return 0;}}
 fail("SYNTHETIC_HTTP_TOKEN_MISSING");return 1;
}
