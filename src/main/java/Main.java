import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);
        
        while (true) {
            System.out.print("$ ");
            String input = scanner.nextLine();
            
            if (input.equals("exit")) {
                break;
            } else if (input.startsWith("echo ")) {
                String content = input.substring(5);
                System.out.println(content);
            } else {
                System.out.println(input + ": command not found");
            }
        }
        
        scanner.close();
    }
}