import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
class HashStdin {public static void main(String[] args)throws Exception {String s=new java.io.BufferedReader(new java.io.InputStreamReader(System.in)).readLine();if(s==null||s.length()<12)throw new IllegalArgumentException();System.out.print(new BCryptPasswordEncoder(12).encode(s));}}
